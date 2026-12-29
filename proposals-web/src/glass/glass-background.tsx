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

/**
 * The background of the application: glass with an olive light shining through it, ink by night and frosted by day.
 *
 * @packageDocumentation
 */

import { useEffect, useRef, useState, useSyncExternalStore, type ReactElement } from "react";

import { afterFirstPaint } from "@/glass/after-paint.ts";
import { ladderFor, type QualityLadder } from "@/glass/glass-quality.ts";
import { createGlassRenderer, type GlassFrost, type GlassPane, type GlassRenderer } from "@/glass/glass-renderer.ts";
import { useReducedMotion } from "@/glass/motion.ts";
import { rendering } from "@/glass/rendering.ts";
import { isDark, subscribeTheme } from "@/theme/theme.ts";

/**
 * The classes of the glass panes the background paints the frost under where the browser draws in software.
 */
export const FROSTED_PANES = ["glass-pane", "glass-pane-strong"] as const;

/** The selector of every frosted pane. */
const FROSTED_SELECTOR = FROSTED_PANES.map((name) => `.${name}`).join(", ");

/**
 * Decides whether the animated background cannot run at all.
 *
 * @remarks
 * Only a browser without WebGL 2 qualifies. Everywhere else the shader runs, and the quality ladder decides how finely:
 * a browser that draws in software, a small touch screen or a device with very few cores starts on the economical
 * ladder, and the renderer measures its own frames and steps up or down from there, which is a better judge of a
 * device than any guess made up front. Reduced motion is not a reason for the still image either: the shader then
 * draws one still frame of itself, in either theme.
 *
 * @returns `true` if the still image should be shown instead of the shader
 */
export function prefersStillImage(): boolean {
  return typeof window === "undefined" || typeof WebGL2RenderingContext === "undefined";
}

/**
 * Picks the quality ladder for this browser and device.
 *
 * @returns the ladder the renderer walks
 */
function ladder(): QualityLadder {
  const smallTouchDevice =
    window.matchMedia("(pointer: coarse)").matches && Math.min(window.innerWidth, window.innerHeight) < 768;
  const veryFewCores = (navigator.hardwareConcurrency ?? 8) <= 2;
  return ladderFor(rendering(), smallTouchDevice || veryFewCores);
}

/**
 * The frost of the glass panes over the background, as their backdrop filter in `styles/glass.css` has it: the
 * background paints it under them where it does so itself.
 */
const PANE_FROST: GlassFrost = { blur: 22, saturation: 1.6 };

/**
 * Reads a CSS color written in hex (`#5865c74d`) or as `rgb(r g b / a)` or `rgba(r, g, b, a)`.
 *
 * @example
 * ```ts
 * parseColor("rgb(88 101 199 / 0.3)"); // [0.345…, 0.396…, 0.780…, 0.3]
 * parseColor("transparent"); // null
 * ```
 *
 * @param value - the color
 * @returns red, green, blue and opacity from zero to one, or `null` if it is not written that way
 */
export function parseColor(value: string): readonly [number, number, number, number] | null {
  const hex = /^\s*#([\da-f]{3,8})\s*$/i.exec(value)?.[1];
  if (hex !== undefined && [3, 4, 6, 8].includes(hex.length)) {
    const digits = hex.length <= 4 ? [...hex].map((digit) => digit + digit) : (hex.match(/../g) ?? []);
    const [red = 0, green = 0, blue = 0, opacity = 255] = digits.map((pair) => Number.parseInt(pair, 16));
    return [red / 255, green / 255, blue / 255, opacity / 255];
  }
  const match = /rgba?\(\s*([\d.]+)[\s,]+([\d.]+)[\s,]+([\d.]+)(?:\s*[,/]\s*([\d.]+)(%?))?\s*\)/.exec(value);
  if (match === null) {
    return null;
  }
  const opacity = match[4] === undefined ? 1 : Number(match[4]) / (match[5] === "%" ? 100 : 1);
  return [Number(match[1]) / 255, Number(match[2]) / 255, Number(match[3]) / 255, opacity];
}

/**
 * Measures the glass panes on the screen around the background, relative to its canvas.
 *
 * @param canvas - the background's canvas
 * @param scope - the screen the panes are on
 * @returns the panes with a size, in CSS pixels from the canvas's top left corner
 */
function measurePanes(canvas: HTMLCanvasElement, scope: Element): GlassPane[] {
  const origin = canvas.getBoundingClientRect();
  const panes: GlassPane[] = [];
  for (const element of scope.querySelectorAll(FROSTED_SELECTOR)) {
    const box = element.getBoundingClientRect();
    if (box.width > 0 && box.height > 0) {
      panes.push({
        x: box.left - origin.left,
        y: box.top - origin.top,
        width: box.width,
        height: box.height,
        radius: Number.parseFloat(getComputedStyle(element).borderTopLeftRadius) || 0,
        tint: null,
      });
    }
  }
  return panes;
}

/**
 * Keeps a renderer told where the glass panes on the screen around it lie: once now, and again in the next frame after
 * a pane or the canvas changed size, the screen's content changed, or anything scrolled, since the canvas stays with
 * the window while the panes go with the page.
 *
 * @param canvas - the background's canvas
 * @param renderer - the renderer to tell
 * @returns a function that stops watching
 */
function watchPanes(canvas: HTMLCanvasElement, renderer: GlassRenderer): () => void {
  // The canvas sits in the background's layer, which sits on the screen with the panes.
  const scope = canvas.parentElement?.parentElement;
  if (scope === null || scope === undefined || !renderer.frosts) {
    return () => undefined;
  }
  let frame = 0;
  const watched = new Set<Element>();
  const sizes = new ResizeObserver(() => schedule());
  const measure = () => {
    frame = 0;
    for (const element of scope.querySelectorAll(FROSTED_SELECTOR)) {
      if (!watched.has(element)) {
        watched.add(element);
        sizes.observe(element);
      }
    }
    renderer.setPanes(measurePanes(canvas, scope));
  };
  const schedule = () => {
    if (frame === 0) {
      frame = requestAnimationFrame(measure);
    }
  };
  const content = new MutationObserver(schedule);
  content.observe(scope, { childList: true, subtree: true });
  sizes.observe(canvas);
  // Scroll events do not bubble; caught on their way down, those of every scrolling box arrive here.
  document.addEventListener("scroll", schedule, { capture: true, passive: true });
  measure();
  return () => {
    cancelAnimationFrame(frame);
    sizes.disconnect();
    content.disconnect();
    document.removeEventListener("scroll", schedule, { capture: true });
  };
}

/**
 * The background of the application: slowly folding glass wherever WebGL 2 runs, drawn as finely as the device
 * affords, and an even gradient of the same ground where it does not.
 *
 * @remarks
 * The glass is as large as the window and stays with it while the page scrolls. The screen's frame must not be
 * transformed or filtered, which would tie the glass to the frame instead.
 *
 * The glass follows the theme: ink in the dark theme, a frosted pale sky in the light one, and it changes in place when
 * the theme does. A visitor who asked for reduced motion gets the shader's still frame, also when asking while the page
 * is open. The container carries a `data-background` attribute naming which of the two is on screen, so the choice can
 * be read off the element instead of being inferred from how the page looks. The background is decoration and hidden
 * from assistive technology.
 *
 * Where the browser draws in software, the background also paints the blur of the glass panes on the screen around it
 * under them, and says so with `data-frost="painted"`: the styles then leave the panes their translucent fill without a
 * backdrop filter, which the compositor would otherwise compute again on every frame.
 *
 * @param props - whether the glass holds still
 * @returns the background layer, behind the screen it is placed first in
 */
export function GlassBackground({ paused = false }: { readonly paused?: boolean } = {}): ReactElement {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const [showStillImage, setShowStillImage] = useState(prefersStillImage);
  const dark = useSyncExternalStore(subscribeTheme, isDark, () => true);
  const rendererRef = useRef<GlassRenderer | null>(null);
  const [frosts, setFrosts] = useState(false);
  const [blank, setBlank] = useState(false);
  const still = showStillImage || blank;
  // Someone who asks their system for less motion while the page is open gets it at once, and back the same way.
  const reducedMotion = useReducedMotion();
  const held = paused || reducedMotion;
  /** Whether the background is held right now, for a renderer that starts after the content has painted. */
  const heldRef = useRef(held);

  useEffect(() => {
    if (showStillImage) {
      return;
    }
    const canvas = canvasRef.current;
    if (canvas === null) {
      return;
    }
    // The content comes first: setting up the drawing blocks the page, most of all without a graphics processor.
    let stop: (() => void) | undefined;
    const cancel = afterFirstPaint(() => {
      stop = start();
    });
    /**
     * Starts the renderer on the canvas and follows the panes.
     *
     * @returns what undoes it, or nothing where the browser cannot draw it
     */
    const start = (): (() => void) | undefined => {
      const renderer = createGlassRenderer(canvas, {
        onUnsupported: () => setShowStillImage(true),
        onBlank: setBlank,
        day: !isDark(),
        ladder: ladder(),
        frost: PANE_FROST,
      });
      if (renderer === null) {
        setShowStillImage(true);
        return undefined;
      }
      rendererRef.current = renderer;
      renderer.setPaused(heldRef.current);
      setFrosts(renderer.frosts);
      const unwatch = watchPanes(canvas, renderer);
      return () => {
        unwatch();
        setFrosts(false);
        setBlank(false);
        rendererRef.current = null;
        renderer.dispose();
      };
    };
    return () => {
      cancel();
      stop?.();
    };
  }, [showStillImage]);

  useEffect(() => {
    rendererRef.current?.setDay(!dark);
  }, [dark]);

  useEffect(() => {
    heldRef.current = held;
    rendererRef.current?.setPaused(held);
  }, [held, showStillImage]);

  return (
    <div
      aria-hidden
      data-background={still ? "still" : "shader"}
      data-frost={frosts && !showStillImage ? "painted" : undefined}
      className="pointer-events-none fixed inset-x-0 top-0 h-lvh overflow-hidden bg-(--glass-ground)"
    >
      {still ? (
        <div className="absolute inset-0 bg-(image:--glass-still)" />
      ) : null}
      {showStillImage ? null : <canvas ref={canvasRef} className={`absolute inset-0 block size-full ${blank ? "invisible" : ""}`} />}
    </div>
  );
}
