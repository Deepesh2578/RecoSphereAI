/**
 * Clamp a score into the inclusive 0..1 range.
 *
 * @throws RangeError when the value is not a finite number.
 */
export function clampScore(score: number): number {
  if (!Number.isFinite(score)) {
    throw new RangeError('score must be a finite number');
  }

  return Math.min(1, Math.max(0, score));
}

/** Format a 0..1 score with fixed precision. */
export function formatScore(score: number, fractionDigits = 2): string {
  return clampScore(score).toFixed(fractionDigits);
}

/** Format a 0..1 ratio as a percentage string. */
export function formatPercent(ratio: number, fractionDigits = 1): string {
  return `${(clampScore(ratio) * 100).toFixed(fractionDigits)}%`;
}
