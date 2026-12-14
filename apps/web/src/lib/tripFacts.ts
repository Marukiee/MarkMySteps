/**
 * The little fact chips on a trip's header card.
 *
 * There is room for four, so they are picked from a fixed priority order and
 * anything without data is skipped. A trip can override the selection (see
 * Reisinstellingen); "auto" simply means "the first four that apply".
 */

import { t, intlLocale } from '../i18n';

export type FactId = 'km' | 'days' | 'stops' | 'photos' | 'travellers' | 'countries';

/**
 * Who travelled: the owner and the companions. Guests only follow along, so
 * they are not counted, the same as in everyone's travel stats.
 */
export function countTravellers(members: { role?: string; pending?: boolean }[]): number {
  // Invited people who have not accepted yet are not travellers.
  return members.filter((m) => m.role !== 'GUEST' && !m.pending).length;
}

export interface FactSource {
  distanceKm: number;
  days: number;
  stops: number;
  photoCount: number;
  travellers: number;
  countries: number;
  /** A city trip (cityTrip in reach.ts): how far it is from home, shown instead of the kilometres walked. */
  cityKm?: number;
}

export interface Fact {
  id: FactId;
  value: string;
  /** Preferred label, and a shorter fallback for when four chips don't fit. */
  label: string;
  shortLabel: string;
  /** A longer label gets a wider tile, so it reads whole. */
  wide?: boolean;
}

/** Priority order used by "auto". */
export const FACT_ORDER: FactId[] = ['km', 'days', 'stops', 'photos', 'travellers', 'countries'];

export const FACT_NAMES: Record<FactId, string> = {
  km: t('trip.facts.name.km'),
  days: t('trip.facts.name.days'),
  stops: t('trip.facts.name.stops'),
  photos: t('trip.facts.name.photos'),
  travellers: t('trip.facts.name.travellers'),
  countries: t('trip.facts.name.countries'),
};

export const MAX_FACTS = 4;

/** Builds a fact, or null when the trip has nothing to say about it. */
function build(id: FactId, src: FactSource): Fact | null {
  switch (id) {
    case 'km':
      if (src.cityKm) {
        const label = t('trip.facts.kmHome');
        return { id, value: src.cityKm.toLocaleString(intlLocale()), label, shortLabel: label, wide: true };
      }
      return src.distanceKm > 0
        ? {
            id,
            value: src.distanceKm.toLocaleString(intlLocale()),
            label: t('common.km'),
            shortLabel: t('common.km'),
          }
        : null;
    case 'days':
      return src.days > 0
        ? {
            id,
            value: String(src.days),
            label: t('trip.facts.days', { count: src.days }),
            shortLabel: t('trip.facts.daysShort', { count: src.days }),
          }
        : null;
    case 'stops':
      // A citytrip is one place, and "1 stops" is not a fact about it — it is
      // the trip. Two or more is a route, and worth a chip; the fourth slot
      // goes to whatever comes next in the order.
      return src.stops > 1
        ? {
            id,
            value: String(src.stops),
            label: t('trip.facts.stops'),
            shortLabel: t('trip.facts.stops'),
          }
        : null;
    case 'photos':
      return src.photoCount > 0
        ? {
            id,
            value: String(src.photoCount),
            label: t('trip.facts.photos', { count: src.photoCount }),
            shortLabel: t('trip.facts.photos', { count: src.photoCount }),
          }
        : null;
    case 'travellers':
      // You always travel with yourself, so one traveller isn't a fact.
      return src.travellers > 1
        ? {
            id,
            value: String(src.travellers),
            label: t('trip.facts.travellers'),
            shortLabel: t('trip.facts.travellersShort'),
          }
        : null;
    case 'countries':
      return src.countries > 0
        ? {
            id,
            value: String(src.countries),
            label: t('trip.facts.countries', { count: src.countries }),
            shortLabel: t('trip.facts.countries', { count: src.countries }),
          }
        : null;
  }
}

/**
 * Resolves the chips to show. `chosen` is the trip's own selection (in its own
 * order); anything it can't fill is topped up from the priority order.
 */
export function resolveFacts(src: FactSource, chosen: FactId[] | null): Fact[] {
  const wanted = chosen && chosen.length > 0 ? chosen : FACT_ORDER;
  const out: Fact[] = [];
  for (const id of wanted) {
    const fact = build(id, src);
    if (fact) out.push(fact);
    if (out.length === MAX_FACTS) return out;
  }
  // A custom selection with unavailable entries falls back to the default order.
  for (const id of FACT_ORDER) {
    if (out.some((f) => f.id === id)) continue;
    const fact = build(id, src);
    if (fact) out.push(fact);
    if (out.length === MAX_FACTS) break;
  }
  return out;
}
