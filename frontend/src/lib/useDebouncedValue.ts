import { useEffect, useState } from 'react';

/**
 * Debounce an input value before it becomes a query key. Rapid keystrokes
 * therefore do not issue one request each.
 */
export function useDebouncedValue<T>(value: T, delayMs = 300): T {
  const [debounced, setDebounced] = useState(value);

  useEffect(() => {
    const handle = setTimeout(() => setDebounced(value), delayMs);
    return () => clearTimeout(handle);
  }, [value, delayMs]);

  return debounced;
}
