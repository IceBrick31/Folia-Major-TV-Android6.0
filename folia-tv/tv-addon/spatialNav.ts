// folia-tv/tv-addon/spatialNav.ts
// 2D geometric TV D-Pad spatial navigation engine for Folia's React UI & TV HUD.
// Supports focus scopes (modal/HUD traps), slider stepping, smooth scroll-into-view,
// and clear visual focus styling for 10-foot viewing.

export type SpatialDirection = 'up' | 'down' | 'left' | 'right';

export interface SpatialRect {
  left: number;
  top: number;
  right: number;
  bottom: number;
  width: number;
  height: number;
}

export interface SpatialCandidate<T = HTMLElement> {
  element: T;
  rect: SpatialRect;
}

const FOCUSABLE_SELECTOR = [
  'button:not([disabled])',
  'a[href]',
  'input:not([disabled]):not([type="hidden"])',
  'select:not([disabled])',
  'textarea:not([disabled])',
  '[role="button"]:not([aria-disabled="true"])',
  '[role="tab"]:not([aria-disabled="true"])',
  '[role="menuitem"]:not([aria-disabled="true"])',
  '[role="option"]:not([aria-disabled="true"])',
  '[data-tv-focusable="true"]',
  '[tabindex]:not([tabindex="-1"])',
].join(',');

export const TV_FOCUSED_CLASS = 'folia-tv-focused';

/**
 * Pure geometric nearest-neighbor scoring function for 2D D-Pad navigation.
 * Prefers candidates aligned along the primary axis and penalizes orthogonal drift.
 */
export function findBestSpatialCandidate<T>(
  origin: SpatialRect,
  candidates: readonly SpatialCandidate<T>[],
  direction: SpatialDirection,
): T | null {
  const originCx = origin.left + origin.width / 2;
  const originCy = origin.top + origin.height / 2;

  let best: T | null = null;
  let bestScore = Number.POSITIVE_INFINITY;

  for (const candidate of candidates) {
    const r = candidate.rect;
    if (r.width <= 0 || r.height <= 0) continue;

    const cx = r.left + r.width / 2;
    const cy = r.top + r.height / 2;

    const dx = cx - originCx;
    const dy = cy - originCy;

    let primaryDist = 0;
    let secondaryDist = 0;
    let hasOverlap = false;

    switch (direction) {
      case 'right':
        if (dx <= 1) continue;
        primaryDist = Math.max(0, r.left - origin.right) + dx * 0.35;
        secondaryDist = Math.abs(dy);
        hasOverlap = r.top < origin.bottom && r.bottom > origin.top;
        break;
      case 'left':
        if (dx >= -1) continue;
        primaryDist = Math.max(0, origin.left - r.right) + Math.abs(dx) * 0.35;
        secondaryDist = Math.abs(dy);
        hasOverlap = r.top < origin.bottom && r.bottom > origin.top;
        break;
      case 'down':
        if (dy <= 1) continue;
        primaryDist = Math.max(0, r.top - origin.bottom) + dy * 0.35;
        secondaryDist = Math.abs(dx);
        hasOverlap = r.left < origin.right && r.right > origin.left;
        break;
      case 'up':
        if (dy >= -1) continue;
        primaryDist = Math.max(0, origin.top - r.bottom) + Math.abs(dy) * 0.35;
        secondaryDist = Math.abs(dx);
        hasOverlap = r.left < origin.right && r.right > origin.left;
        break;
    }

    // Strongly favor aligned items (same row/column) to avoid diagonal jumps.
    const orthogonalWeight = hasOverlap ? 1.15 : 2.8;
    const score = primaryDist + secondaryDist * orthogonalWeight;

    if (score < bestScore) {
      bestScore = score;
      best = candidate.element;
    }
  }

  return best;
}

function isElementVisible(el: HTMLElement): boolean {
  if (!el.isConnected) return false;
  if (el.getAttribute('aria-hidden') === 'true') return false;
  if (el.dataset.tvIgnore === 'true') return false;

  const style = window.getComputedStyle(el);
  if (style.display === 'none' || style.visibility === 'hidden' || style.pointerEvents === 'none') {
    return false;
  }
  if (Number.parseFloat(style.opacity) <= 0.02) {
    return false;
  }

  const rect = el.getBoundingClientRect();
  return rect.width >= 4 && rect.height >= 4;
}

/**
 * Resolves the topmost active focus scope (e.g. open TV HUD or Folia modal dialog).
 */
export function resolveActiveFocusScope(root: Document = document): ParentNode {
  const tvScopes = Array.from(root.querySelectorAll<HTMLElement>('[data-tv-focus-scope="modal"]')).filter(isElementVisible);
  if (tvScopes.length > 0) {
    return tvScopes[tvScopes.length - 1]!;
  }

  const dialogs = Array.from(root.querySelectorAll<HTMLElement>('[role="dialog"], [aria-modal="true"]')).filter(isElementVisible);
  if (dialogs.length > 0) {
    return dialogs[dialogs.length - 1]!;
  }

  return root.body;
}

export function collectFocusableElements(scope: ParentNode): HTMLElement[] {
  const raw = Array.from(scope.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR));
  return raw.filter(isElementVisible);
}

export interface SpatialNavigatorOptions {
  onBack?: () => boolean;
  onMenu?: () => boolean;
  onMediaKey?: (action: 'play-pause' | 'next' | 'previous') => void;
}

export class TvSpatialNavigator {
  private currentFocus: HTMLElement | null = null;
  private readonly options: SpatialNavigatorOptions;
  private boundKeyDown: ((event: KeyboardEvent) => void) | null = null;

  constructor(options: SpatialNavigatorOptions = {}) {
    this.options = options;
  }

  start(): void {
    if (this.boundKeyDown || typeof window === 'undefined') return;
    document.documentElement.classList.add('folia-tv-mode');

    this.boundKeyDown = (event: KeyboardEvent) => this.handleKeyDown(event);
    window.addEventListener('keydown', this.boundKeyDown, { capture: true });
  }

  stop(): void {
    if (this.boundKeyDown && typeof window !== 'undefined') {
      window.removeEventListener('keydown', this.boundKeyDown, { capture: true });
      this.boundKeyDown = null;
    }
    this.clearFocusHighlight();
    document.documentElement.classList.remove('folia-tv-mode');
  }

  focusElement(el: HTMLElement | null): boolean {
    if (!el || !isElementVisible(el)) return false;
    this.clearFocusHighlight();
    this.currentFocus = el;
    el.classList.add(TV_FOCUSED_CLASS);

    if (el.tabIndex < 0 && el.tagName !== 'BUTTON' && el.tagName !== 'A' && el.tagName !== 'INPUT') {
      el.setAttribute('tabindex', '0');
    }

    try {
      el.focus({ preventScroll: true });
      el.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'smooth' });
    } catch {
      el.focus();
    }
    return true;
  }

  focusFirstInActiveScope(): boolean {
    const scope = resolveActiveFocusScope();
    const candidates = collectFocusableElements(scope);
    const preferred = candidates.find((el) => el.dataset.tvAutofocus === 'true') ?? candidates[0] ?? null;
    return this.focusElement(preferred);
  }

  move(direction: SpatialDirection): boolean {
    const scope = resolveActiveFocusScope();
    const elements = collectFocusableElements(scope);
    if (elements.length === 0) return false;

    const active = this.resolveCurrentFocus(scope, elements);
    if (!active) {
      return this.focusElement(elements[0]!);
    }

    // Handle range sliders smoothly with left/right D-Pad
    if (active instanceof HTMLInputElement && active.type === 'range' && (direction === 'left' || direction === 'right')) {
      const step = Number(active.step) || (Number(active.max || 100) - Number(active.min || 0)) / 20;
      const current = Number(active.value) || 0;
      const delta = direction === 'right' ? step : -step;
      const min = active.min !== '' ? Number(active.min) : 0;
      const max = active.max !== '' ? Number(active.max) : 100;
      const next = Math.max(min, Math.min(max, current + delta));
      active.value = String(next);
      active.dispatchEvent(new Event('input', { bubbles: true }));
      active.dispatchEvent(new Event('change', { bubbles: true }));
      return true;
    }

    const originRect = active.getBoundingClientRect();
    const candidates: SpatialCandidate<HTMLElement>[] = elements
      .filter((el) => el !== active)
      .map((element) => ({ element, rect: element.getBoundingClientRect() }));

    const next = findBestSpatialCandidate(originRect, candidates, direction);
    if (!next) return false;
    return this.focusElement(next);
  }

  activateCurrent(): boolean {
    const scope = resolveActiveFocusScope();
    const elements = collectFocusableElements(scope);
    const active = this.resolveCurrentFocus(scope, elements);
    if (!active) return false;

    if (active instanceof HTMLInputElement && (active.type === 'text' || active.type === 'search' || active.type === 'url' || active.type === 'password')) {
      active.focus();
      return true;
    }

    active.click();
    return true;
  }

  private resolveCurrentFocus(scope: ParentNode, elements: HTMLElement[]): HTMLElement | null {
    const domActive = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    if (domActive && elements.includes(domActive)) {
      this.currentFocus = domActive;
      return domActive;
    }
    if (this.currentFocus && elements.includes(this.currentFocus) && (scope === document.body || scope.contains(this.currentFocus))) {
      return this.currentFocus;
    }
    return null;
  }

  private clearFocusHighlight(): void {
    if (this.currentFocus) {
      this.currentFocus.classList.remove(TV_FOCUSED_CLASS);
      this.currentFocus = null;
    }
  }

  private handleKeyDown(event: KeyboardEvent): void {
    const target = event.target as HTMLElement | null;
    const isTypingInTextInput =
      target instanceof HTMLTextAreaElement ||
      (target instanceof HTMLInputElement &&
        ['text', 'search', 'url', 'password', 'email', 'number'].includes(target.type));

    // Hardware media keys always work
    if (event.key === 'MediaPlayPause' || event.key === 'MediaPlay' || event.key === 'MediaPause') {
      event.preventDefault();
      this.options.onMediaKey?.('play-pause');
      return;
    }
    if (event.key === 'MediaTrackNext') {
      event.preventDefault();
      this.options.onMediaKey?.('next');
      return;
    }
    if (event.key === 'MediaTrackPrevious') {
      event.preventDefault();
      this.options.onMediaKey?.('previous');
      return;
    }

    // TV Menu key (Android KEYCODE_MENU -> ContextMenu / F1 / 'm' when not typing)
    if (event.key === 'ContextMenu' || event.key === 'F1' || (!isTypingInTextInput && event.key === 'F10')) {
      if (this.options.onMenu?.()) {
        event.preventDefault();
        event.stopPropagation();
      }
      return;
    }

    // TV Back key
    if (event.key === 'Escape' || event.key === 'GoBack' || event.key === 'BrowserBack' || (!isTypingInTextInput && event.key === 'Backspace')) {
      if (this.options.onBack?.()) {
        event.preventDefault();
        event.stopPropagation();
      }
      return;
    }

    // While editing a text field, let left/right move cursor; up/down still escapes the field.
    if (isTypingInTextInput && (event.key === 'ArrowLeft' || event.key === 'ArrowRight')) {
      return;
    }

    const directionMap: Record<string, SpatialDirection | undefined> = {
      ArrowUp: 'up',
      ArrowDown: 'down',
      ArrowLeft: 'left',
      ArrowRight: 'right',
    };
    const dir = directionMap[event.key];
    if (dir) {
      const moved = this.move(dir);
      if (moved) {
        event.preventDefault();
        event.stopPropagation();
      }
      return;
    }

    if ((event.key === 'Enter' || event.key === 'NumpadEnter') && !isTypingInTextInput) {
      if (this.currentFocus && this.currentFocus.classList.contains(TV_FOCUSED_CLASS)) {
        // Native buttons handle Enter automatically when focused; only synthesize for custom role="button"
        if (this.currentFocus.tagName !== 'BUTTON' && this.currentFocus.tagName !== 'A') {
          event.preventDefault();
          this.currentFocus.click();
        }
      }
    }
  }
}
