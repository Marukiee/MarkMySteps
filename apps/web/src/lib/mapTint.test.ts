import { describe, expect, it } from 'vitest';
import { groundTarget, mixColor, parseColor, tintGround, tintValue, type GroundMap } from './mapTint';

describe('map tint', () => {
  it('reads the colours a map style writes', () => {
    expect(parseColor('#fff')).toEqual([255, 255, 255, 1]);
    expect(parseColor('rgba(10, 20, 30, 0.5)')).toEqual([10, 20, 30, 0.5]);
    const hsl = parseColor('hsl(0, 100%, 50%)')!;
    expect(hsl.map(Math.round)).toEqual([255, 0, 0, 1]);
    expect(parseColor('interpolate')).toBeNull();
  });

  it('a yellow cover warms a grey map, a blue one cools it', () => {
    const grey = parseColor('#e0e0e0')!;
    const warm = mixColor(grey, groundTarget('#d4a017', false)!, 0.16);
    const cool = mixColor(grey, groundTarget('#2f7fd4', false)!, 0.16);
    expect(warm[0]).toBeGreaterThan(warm[2]);
    expect(cool[2]).toBeGreaterThan(cool[0]);
  });

  it('a nearly grey cover leaves the map as it is', () => {
    expect(groundTarget('#808282', false)).toBeNull();
  });

  it('tints colours inside a zoom ramp and leaves the rest of the expression alone', () => {
    const ramp = ['interpolate', ['linear'], ['zoom'], 5, '#ffffff', 10, 'rgba(0,0,0,1)'];
    const out = tintValue(ramp, [255, 0, 0, 1], 0.5) as unknown[];
    expect(out.slice(0, 3)).toEqual(['interpolate', ['linear'], ['zoom']]);
    expect(out[4]).toBe('rgba(255,128,128,1)');
    expect(out[6]).toBe('rgba(128,0,0,1)');
  });

  it('tints only the ground, puts it back, and follows a new style', () => {
    const paint: Record<string, unknown> = {
      'bg/background-color': '#f0f0f0',
      'water/fill-color': '#c0d0e0',
      'route/line-color': '#ff0000',
      'label/text-color': '#333333',
    };
    const map: GroundMap = {
      getStyle: () => ({
        layers: [
          { id: 'bg', type: 'background' },
          { id: 'water', type: 'fill', source: 'openmaptiles' },
          { id: 'route', type: 'line', source: 'route-1' },
          { id: 'label', type: 'symbol', source: 'openmaptiles' },
        ],
      }),
      getSource: (id) => ({ type: id === 'openmaptiles' ? 'vector' : 'geojson' }),
      getPaintProperty: (l, p) => paint[`${l}/${p}`],
      setPaintProperty: (l, p, v) => {
        paint[`${l}/${p}`] = v;
      },
    };
    tintGround(map, '#d4a017', false);
    expect(paint['bg/background-color']).not.toBe('#f0f0f0');
    expect(paint['route/line-color']).toBe('#ff0000');
    expect(paint['label/text-color']).toBe('#333333');
    tintGround(map, null, false);
    expect(paint['bg/background-color']).toBe('#f0f0f0');
    // A theme swap writes the dark style's own colour: that is the new original.
    paint['bg/background-color'] = '#101010';
    tintGround(map, null, true);
    expect(paint['bg/background-color']).toBe('#101010');
  });
});
