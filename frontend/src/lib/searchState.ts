/**
 * Tiny framework-free debouncer used by the search page. Keeping the timing
 * logic outside React makes it testable without a DOM environment.
 */
export interface Debouncer<T> {
  schedule(value: T): void;
  cancel(): void;
  flush(): void;
}

export function createDebouncer<T>(
  delayMs: number,
  onValue: (value: T) => void,
): Debouncer<T> {
  let handle: ReturnType<typeof setTimeout> | null = null;
  let pending: { value: T } | null = null;

  const clear = () => {
    if (handle !== null) {
      clearTimeout(handle);
      handle = null;
    }
  };

  const fire = () => {
    handle = null;
    if (pending === null) {
      return;
    }
    const value = pending.value;
    pending = null;
    onValue(value);
  };

  return {
    schedule(value: T) {
      clear();
      pending = { value };
      handle = setTimeout(fire, delayMs);
    },
    cancel() {
      clear();
      pending = null;
    },
    flush() {
      clear();
      fire();
    },
  };
}
