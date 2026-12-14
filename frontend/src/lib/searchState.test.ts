import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createDebouncer } from './searchState';

describe('createDebouncer', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('emits only the latest value after the delay', () => {
    const values: string[] = [];
    const debouncer = createDebouncer<string>(300, (value) => values.push(value));

    debouncer.schedule('a');
    vi.advanceTimersByTime(100);
    debouncer.schedule('ab');
    vi.advanceTimersByTime(100);
    debouncer.schedule('abc');

    expect(values).toEqual([]);
    vi.advanceTimersByTime(299);
    expect(values).toEqual([]);
    vi.advanceTimersByTime(1);
    expect(values).toEqual(['abc']);
  });

  it('cancel prevents a pending emission', () => {
    const onValue = vi.fn();
    const debouncer = createDebouncer<string>(300, onValue);

    debouncer.schedule('a');
    debouncer.cancel();
    vi.advanceTimersByTime(1000);

    expect(onValue).not.toHaveBeenCalled();
  });

  it('flush emits immediately and does not emit twice', () => {
    const onValue = vi.fn();
    const debouncer = createDebouncer<string>(300, onValue);

    debouncer.schedule('a');
    debouncer.flush();

    expect(onValue).toHaveBeenCalledTimes(1);
    expect(onValue).toHaveBeenCalledWith('a');

    vi.advanceTimersByTime(1000);
    expect(onValue).toHaveBeenCalledTimes(1);
  });
});
