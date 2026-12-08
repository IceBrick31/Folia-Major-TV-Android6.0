// folia-tv/tv-addon/__tests__/spatialNav.test.ts
import { describe, expect, it } from 'vitest';
import { findBestSpatialCandidate, type SpatialCandidate, type SpatialRect } from '../spatialNav';

const makeRect = (left: number, top: number, width = 100, height = 60): SpatialRect => ({
  left,
  top,
  right: left + width,
  bottom: top + height,
  width,
  height,
});

describe('findBestSpatialCandidate', () => {
  const candidates: SpatialCandidate<string>[] = [
    { element: 'top-left', rect: makeRect(0, 0) },
    { element: 'top-mid', rect: makeRect(140, 0) },
    { element: 'top-right', rect: makeRect(280, 0) },
    { element: 'mid-left', rect: makeRect(0, 100) },
    { element: 'mid-mid', rect: makeRect(140, 100) },
    { element: 'mid-right', rect: makeRect(280, 100) },
    { element: 'bot-mid', rect: makeRect(140, 200) },
  ];

  it('moves right to the directly adjacent item in the same row', () => {
    const origin = makeRect(0, 0);
    const result = findBestSpatialCandidate(
      origin,
      candidates.filter((c) => c.element !== 'top-left'),
      'right',
    );
    expect(result).toBe('top-mid');
  });

  it('moves down to the aligned column instead of a diagonal card', () => {
    const origin = makeRect(140, 0);
    const result = findBestSpatialCandidate(
      origin,
      candidates.filter((c) => c.element !== 'top-mid'),
      'down',
    );
    expect(result).toBe('mid-mid');
  });

  it('moves up from bottom row back to center row', () => {
    const origin = makeRect(140, 200);
    const result = findBestSpatialCandidate(
      origin,
      candidates.filter((c) => c.element !== 'bot-mid'),
      'up',
    );
    expect(result).toBe('mid-mid');
  });

  it('returns null when no candidate exists in the requested direction', () => {
    const origin = makeRect(0, 0);
    const result = findBestSpatialCandidate(
      origin,
      candidates.filter((c) => c.element !== 'top-left'),
      'left',
    );
    expect(result).toBeNull();
  });
});
