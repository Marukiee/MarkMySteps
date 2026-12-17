import { describe, expect, it } from 'vitest';
import { timeGap } from './timeGap';

describe('timeGap', () => {
  it('says nothing when the clocks agree', () => {
    expect(timeGap(4 * 3600, 4 * 60)).toBeNull();
    expect(timeGap(0, 0)).toBeNull();
  });
  it('counts forward and back', () => {
    expect(timeGap(4 * 3600, 60)).toEqual({ text: '+3', one: false });
    expect(timeGap(0, 60)).toEqual({ text: '-1', one: true });
    expect(timeGap(-5 * 3600, 60)).toEqual({ text: '-6', one: false });
  });
  it('keeps half and quarter hours', () => {
    expect(timeGap(5.5 * 3600, 60)).toEqual({ text: '+4:30', one: false });
    expect(timeGap(5.75 * 3600, 60)).toEqual({ text: '+4:45', one: false });
    expect(timeGap(-3.5 * 3600, 0)).toEqual({ text: '-3:30', one: false });
    expect(timeGap(1800, 0)).toEqual({ text: '+0:30', one: false });
  });
});
