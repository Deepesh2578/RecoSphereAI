import { describe, expect, it } from 'vitest';
import { clampScore, formatPercent, formatScore } from './format';

describe('clampScore', () => {
  it('keeps values inside the unit interval', () => {
    expect(clampScore(0)).toBe(0);
    expect(clampScore(0.42)).toBe(0.42);
    expect(clampScore(1)).toBe(1);
  });

  it('clamps out-of-range values', () => {
    expect(clampScore(-3)).toBe(0);
    expect(clampScore(9)).toBe(1);
  });

  it('rejects non-finite values', () => {
    expect(() => clampScore(Number.NaN)).toThrow(RangeError);
    expect(() => clampScore(Number.POSITIVE_INFINITY)).toThrow(RangeError);
  });
});

describe('formatScore', () => {
  it('formats with the requested precision', () => {
    expect(formatScore(0.1234)).toBe('0.12');
    expect(formatScore(0.1234, 3)).toBe('0.123');
  });
});

describe('formatPercent', () => {
  it('formats a ratio as a percentage', () => {
    expect(formatPercent(0.5)).toBe('50.0%');
    expect(formatPercent(1.4)).toBe('100.0%');
  });
});
