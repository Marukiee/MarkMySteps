import { describe, expect, it, vi } from 'vitest';

// The airport list reads the home airports from the preferences, which load the language; not needed here.
vi.mock('./prefs', () => ({ getDefaultAirports: () => [] }));
import { nearestAirport } from './airports';

describe('nearestAirport', () => {
  it('takes the hub within reach over a smaller airport in town', () => {
    // Stockholm: Arlanda, not Bromma.
    expect(nearestAirport(18.07, 59.33)?.iata).toBe('ARN');
  });

  it('keeps a city its own airport when no hub is close', () => {
    // Eindhoven and Rotterdam keep their own.
    expect(nearestAirport(5.48, 51.44)?.iata).toBe('EIN');
    expect(nearestAirport(4.48, 51.92)?.iata).toBe('RTM');
  });
});
