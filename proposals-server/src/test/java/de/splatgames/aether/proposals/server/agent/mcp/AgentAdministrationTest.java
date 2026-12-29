/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.proposals.server.agent.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.account.web.v1.AccountAdminController;
import de.splatgames.aether.proposals.server.identity.registration.ProjectInvitations;
import de.splatgames.aether.proposals.server.notification.web.NotificationSettingsController;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.project.MemberRole;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.MethodModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ConstantDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Holds that an agent never uses an administrator right: no tool's handler reaches one, and the check for one refuses
 * an agent also when its person is an administrator.
 *
 * <p>The walk reads the compiled server classes and follows every call, method reference and lambda from each tool's
 * controller method through the server's own code; a call on an interface or an overridable method follows every
 * implementation. It over-approximates on purpose: a path that is never taken still fails the test, and the fix then
 * is to split the method, not to weaken the walk.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AgentAdministrationTest {

    /**
     * The internal name prefix of the server's own classes.
     */
    @NotNull
    private static final String OWN = "de/splatgames/aether/proposals/server/";

    /**
     * The methods that grant an administrator right, as owner, name and descriptor-less key.
     */
    @NotNull
    private static final Set<String> ADMINISTRATION = Set.of(
            internal(CurrentAccount.class) + ".requireAdministrator",
            internal(Account.class) + ".administrator");

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * The check under test.
     */
    @Autowired
    private CurrentAccount current;

    /**
     * Finds the shared administrator.
     */
    @Autowired
    private AccountRows rows;

    /**
     * The invitations into projects.
     */
    @Autowired
    private ProjectInvitations invitations;

    /**
     * The mail and feed key settings.
     */
    @Autowired
    private NotificationSettingsController notificationSettings;

    /**
     * Puts the security context back.
     */
    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("no tool's handler reaches a check that grants an administrator right, through any call")
    void noToolReachesAdministration() throws IOException, URISyntaxException {
        final Classes classes = Classes.load();
        final List<String> reached = new ArrayList<>();
        for (final AgentToolCatalog.Entry entry : AgentToolCatalog.tools()) {
            final String owner = internal(entry.controller());
            classes.find(owner, entry.method()).forEach(start -> classes.pathTo(start, ADMINISTRATION)
                    .ifPresent(path -> reached.add(entry.name() + ": " + String.join(" -> ", path))));
        }
        assertThat(classes.size()).as("the walk sees the server's classes").isGreaterThan(100);
        assertThat(reached).as("tools that reach an administrator right").isEmpty();
    }

    @Test
    @DisplayName("the walk finds an administrator right where one is used, so an empty result means something")
    void walkFindsAdministration() throws IOException, URISyntaxException {
        final Classes classes = Classes.load();
        final List<Node> starts = classes.find(internal(AccountAdminController.class), "list");
        assertThat(starts).isNotEmpty();
        assertThat(starts).anySatisfy(start -> assertThat(classes.pathTo(start, ADMINISTRATION)).isPresent());
    }

    @Test
    @DisplayName("an agent with an administrator's token is refused an administrator's action; the person is not")
    void agentIsRefused() {
        ApiClient.administrator(this.port);
        final UsernamePasswordAuthenticationToken person =
                UsernamePasswordAuthenticationToken.authenticated(ApiClient.ADMIN, null, List.of());
        SecurityContextHolder.getContext().setAuthentication(person);
        assertThat(CurrentAccount.agentActing()).isFalse();
        assertThat(this.current.requireAdministrator().username()).isEqualTo(ApiClient.ADMIN);

        final UsernamePasswordAuthenticationToken agent =
                UsernamePasswordAuthenticationToken.authenticated(ApiClient.ADMIN, null, List.of());
        agent.setDetails(Actor.agent(PersonId.of(this.current.require().id()), "Helper"));
        SecurityContextHolder.getContext().setAuthentication(agent);
        assertThat(CurrentAccount.agentActing()).isTrue();
        assertThatThrownBy(this.current::requireAdministrator).isInstanceOf(ApiException.class)
                .hasMessageContaining("never uses administrator rights");
    }

    @Test
    @DisplayName("an agent of an administrator who owns the project cannot invite, since the link creates an account")
    void agentCannotInvite() {
        ApiClient.administrator(this.port);
        final Account administrator = this.rows.findByUsername(ApiClient.ADMIN).orElseThrow();
        final Actor agent = Actor.agent(PersonId.of(administrator.id()), "Helper");
        assertThatThrownBy(() -> this.invitations.invite(agent, administrator, "any-project", "new@example.org",
                MemberRole.MEMBER, Locale.ENGLISH)).isInstanceOf(ApiException.class)
                .hasMessageContaining("never uses administrator rights");
    }

    @Test
    @DisplayName("an agent cannot make a feed key, a credential that outlives its token")
    void agentCannotMakeFeedKey() {
        ApiClient.administrator(this.port);
        final Account administrator = this.rows.findByUsername(ApiClient.ADMIN).orElseThrow();
        final UsernamePasswordAuthenticationToken agent =
                UsernamePasswordAuthenticationToken.authenticated(ApiClient.ADMIN, null, List.of());
        agent.setDetails(Actor.agent(PersonId.of(administrator.id()), "Helper"));
        SecurityContextHolder.getContext().setAuthentication(agent);
        assertThatThrownBy(this.notificationSettings::regenerate).isInstanceOf(ApiException.class)
                .hasMessageContaining("an agent cannot");
    }

    /**
     * Returns the internal name of a class.
     *
     * @param type the class
     * @return the name with slashes
     */
    @NotNull
    private static String internal(@NotNull final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    /**
     * A method in the walk.
     *
     * @param owner      the internal name of the class that declares or is called with it
     * @param name       the method name
     * @param descriptor the method descriptor
     */
    private record Node(@NotNull String owner, @NotNull String name, @NotNull String descriptor) {

        /**
         * Returns the node for reading.
         *
         * @return owner, name and descriptor
         */
        @NotNull
        @Override
        public String toString() {
            return this.owner.substring(this.owner.lastIndexOf('/') + 1) + "." + this.name;
        }
    }

    /**
     * The compiled server classes, with their subtypes.
     *
     * @param models   the classes by internal name
     * @param subtypes the direct subtypes and implementations by internal name
     */
    private record Classes(@NotNull Map<String, ClassModel> models, @NotNull Map<String, Set<String>> subtypes) {

        /**
         * Reads every class of the server from the directory its catalog was compiled to.
         *
         * @return the classes
         * @throws IOException        if a class cannot be read
         * @throws URISyntaxException if the class directory has no file address
         */
        @NotNull
        static Classes load() throws IOException, URISyntaxException {
            final Path root = Path.of(AgentToolCatalog.class.getProtectionDomain().getCodeSource().getLocation()
                    .toURI());
            final Map<String, ClassModel> models = new HashMap<>();
            final Map<String, Set<String>> subtypes = new HashMap<>();
            try (Stream<Path> files = Files.walk(root.resolve(OWN))) {
                for (final Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                    final ClassModel model;
                    try (InputStream in = Files.newInputStream(file)) {
                        model = ClassFile.of().parse(in.readAllBytes());
                    }
                    final String name = model.thisClass().asInternalName();
                    models.put(name, model);
                    model.superclass().ifPresent(parent -> subtypes.computeIfAbsent(parent.asInternalName(),
                            key -> new HashSet<>()).add(name));
                    model.interfaces().forEach(parent -> subtypes.computeIfAbsent(parent.asInternalName(),
                            key -> new HashSet<>()).add(name));
                }
            } catch (final UncheckedIOException failure) {
                throw failure.getCause();
            }
            return new Classes(models, subtypes);
        }

        /**
         * Returns how many classes were read.
         *
         * @return the count
         */
        int size() {
            return this.models.size();
        }

        /**
         * Returns the methods of a class with a name, in every overload.
         *
         * @param owner the internal class name
         * @param name  the method name
         * @return the methods
         */
        @NotNull
        List<Node> find(@NotNull final String owner, @NotNull final String name) {
            final ClassModel model = this.models.get(owner);
            if (model == null) {
                return List.of();
            }
            return model.methods().stream().filter(method -> method.methodName().equalsString(name))
                    .map(method -> new Node(owner, name, method.methodType().stringValue())).toList();
        }

        /**
         * Looks for a call path from a method to one of the target methods.
         *
         * @param start   the method to start from
         * @param targets the targets, as internal owner name, a dot and the method name
         * @return the path, empty if no target is reachable
         */
        @NotNull
        Optional<List<String>> pathTo(@NotNull final Node start, @NotNull final Set<String> targets) {
            final Map<Node, Node> parents = new HashMap<>();
            final Set<Node> seen = new HashSet<>(List.of(start));
            final Deque<Node> open = new ArrayDeque<>(List.of(start));
            while (!open.isEmpty()) {
                final Node node = open.removeFirst();
                if (targets.contains(node.owner() + "." + node.name())) {
                    final List<String> path = new ArrayList<>();
                    for (Node step = node; step != null; step = parents.get(step)) {
                        path.addFirst(step.toString());
                    }
                    return Optional.of(path);
                }
                for (final Node next : this.callees(node)) {
                    if (seen.add(next)) {
                        parents.put(next, node);
                        open.addLast(next);
                    }
                }
            }
            return Optional.empty();
        }

        /**
         * Returns what a method may call: the server methods its body calls or references, and the bodies that
         * may run for it, its declaration in a supertype and its overrides in every subtype.
         *
         * @param node the method
         * @return the callees
         */
        @NotNull
        private List<Node> callees(@NotNull final Node node) {
            final List<Node> callees = new ArrayList<>();
            for (final String type : this.related(node.owner())) {
                final ClassModel model = this.models.get(type);
                if (!type.equals(node.owner())) {
                    callees.add(new Node(type, node.name(), node.descriptor()));
                }
                final MethodModel method = declared(model, node);
                if (method == null || method.code().isEmpty()) {
                    continue;
                }
                for (final CodeElement element : method.code().orElseThrow()) {
                    if (element instanceof final InvokeInstruction call) {
                        own(call.owner().asInternalName(), call.name().stringValue(), call.type().stringValue())
                                .ifPresent(callees::add);
                    } else if (element instanceof final InvokeDynamicInstruction dynamic) {
                        for (final ConstantDesc argument : dynamic.bootstrapArgs()) {
                            if (argument instanceof final DirectMethodHandleDesc handle) {
                                final String owner = handle.owner().descriptorString();
                                own(owner.substring(1, owner.length() - 1), handle.methodName(),
                                        handle.lookupDescriptor()).ifPresent(callees::add);
                            }
                        }
                    }
                }
            }
            return callees;
        }

        /**
         * Returns a class with its server supertypes and all its server subtypes.
         *
         * @param owner the internal class name
         * @return the related classes the walk has read, the class itself first
         */
        @NotNull
        private List<String> related(@NotNull final String owner) {
            final List<String> related = new ArrayList<>();
            if (this.models.containsKey(owner)) {
                related.add(owner);
            }
            ClassModel model = this.models.get(owner);
            while (model != null) {
                final String parent = model.superclass().map(ClassEntry::asInternalName).orElse("");
                model = this.models.get(parent);
                if (model != null) {
                    related.add(parent);
                }
            }
            final Deque<String> open = new ArrayDeque<>(this.subtypes.getOrDefault(owner, Set.of()));
            final Set<String> seen = new HashSet<>();
            while (!open.isEmpty()) {
                final String type = open.removeFirst();
                if (seen.add(type) && this.models.containsKey(type)) {
                    related.add(type);
                    open.addAll(this.subtypes.getOrDefault(type, Set.of()));
                }
            }
            return related;
        }

        /**
         * Returns a call target if it is server code.
         *
         * @param owner      the internal class name
         * @param name       the method name
         * @param descriptor the method descriptor
         * @return the node, empty for a call outside the server
         */
        @NotNull
        private static Optional<Node> own(@NotNull final String owner, @NotNull final String name,
                                          @NotNull final String descriptor) {
            return owner.startsWith(OWN) ? Optional.of(new Node(owner, name, descriptor)) : Optional.empty();
        }

        /**
         * Returns the method a class itself declares for a node.
         *
         * @param model the class
         * @param node  the method
         * @return the declaration, or {@code null} if the class does not declare it
         */
        @Nullable
        private static MethodModel declared(@NotNull final ClassModel model, @NotNull final Node node) {
            for (final MethodModel method : model.methods()) {
                if (method.methodName().equalsString(node.name())
                        && method.methodType().equalsString(node.descriptor())) {
                    return method;
                }
            }
            return null;
        }
    }
}
