import ExecutionEnvironment from '@docusaurus/ExecutionEnvironment';

const SEARCH_INPUT_SELECTOR = '.navbar__search-input';
const EDITABLE_TAGS = new Set(['INPUT', 'TEXTAREA', 'SELECT']);

function isEditableElement(el: Element | null): boolean {
  if (!el) {
    return false;
  }
  if (EDITABLE_TAGS.has(el.tagName)) {
    return true;
  }
  return el instanceof HTMLElement && el.isContentEditable;
}

let refocusTimer: number | null = null;
let suppressSlashUntil = 0;

function clearRefocusTimer(): void {
  if (refocusTimer !== null) {
    window.clearTimeout(refocusTimer);
    refocusTimer = null;
  }
}

function handleBeforeInput(event: InputEvent): void {
  if (
    Date.now() < suppressSlashUntil &&
    event.data === '/' &&
    event.target instanceof HTMLInputElement &&
    event.target.matches(SEARCH_INPUT_SELECTOR)
  ) {
    suppressSlashUntil = 0;
    event.preventDefault();
  }
}

function focusSearchInput(triggeredBySlash = false): void {
  const input = document.querySelector<HTMLInputElement>(SEARCH_INPUT_SELECTOR);
  if (!input) {
    return;
  }

  clearRefocusTimer();
  const prevValue = input.value;
  if (triggeredBySlash) {
    suppressSlashUntil = Date.now() + 120;
  }

  // Focus after the current key event finishes so "/" never leaks into the newly focused input.
  window.requestAnimationFrame(() => {
    const target = document.querySelector<HTMLInputElement>(SEARCH_INPUT_SELECTOR);
    if (!target) {
      return;
    }
    target.dispatchEvent(new MouseEvent('mouseenter', {bubbles: true}));
    target.focus({preventScroll: true});
    if (triggeredBySlash && target.value === `${prevValue}/`) {
      target.value = prevValue;
    }
    if (target.value) {
      target.select();
    }

    // Guard against autocomplete.js wrapping/detaching the input on its very first load.
    refocusTimer = window.setTimeout(() => {
      refocusTimer = null;
      const active = document.activeElement;
      if (active && active !== document.body && active !== document.documentElement) {
        return;
      }
      const currentInput = document.querySelector<HTMLInputElement>(SEARCH_INPUT_SELECTOR);
      currentInput?.focus({preventScroll: true});
    }, 150);
  });
}

function handleKeyDown(event: KeyboardEvent): void {
  if (event.defaultPrevented) {
    return;
  }

  const active = document.activeElement;

  // Always allow Escape to blur the search input cleanly and cancel any pending refocus timer.
  if (
    event.key === 'Escape' &&
    active instanceof HTMLInputElement &&
    active.matches(SEARCH_INPUT_SELECTOR)
  ) {
    clearRefocusTimer();
    active.blur();
    return;
  }

  const isK =
    event.code === 'KeyK' ||
    event.key?.toLowerCase() === 'k' ||
    event.keyCode === 75;

  // Support both Cmd+K (macOS) and Ctrl+K (all platforms, external keyboards, Chinese IMEs).
  if ((event.metaKey || event.ctrlKey) && !event.altKey && !event.shiftKey && isK) {
    event.preventDefault();
    event.stopPropagation();
    event.stopImmediatePropagation();
    focusSearchInput();
    return;
  }

  // Standard "/" shortcut to open search when not typing in an input/editable field.
  if (
    !event.metaKey &&
    !event.ctrlKey &&
    !event.altKey &&
    !event.shiftKey &&
    (event.key === '/' || event.code === 'Slash') &&
    !isEditableElement(active)
  ) {
    event.preventDefault();
    event.stopPropagation();
    event.stopImmediatePropagation();
    focusSearchInput(true);
  }
}

if (ExecutionEnvironment.canUseDOM) {
  window.addEventListener('keydown', handleKeyDown, {capture: true});
  window.addEventListener('beforeinput', handleBeforeInput as EventListener, {capture: true});
  window.addEventListener('pointerdown', clearRefocusTimer, {capture: true});
}
