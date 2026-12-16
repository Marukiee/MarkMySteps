import { useEffect, useState } from 'react';
import { useLocation } from 'react-router-dom';
import { api } from '../api/client';
import type { Trip } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { clearStoppedByUser, wasStoppedByUser } from '../lib/trackStop';
import { isNative } from '../tracking/tracker';
import { onTrackerChange, startTracking, TrackerState } from '../tracking/tracker';
import { t } from '../i18n';
import { tr } from '../i18n/rich';
import './tracking-prompt.css';
import { endOfLastDay, startOfFirstDay } from '../lib/tripDays';
import { inSentence } from '../lib/nameLimits';

const DISMISS_KEY = 'mms.trackprompt.dismissed';
const DAY = 86_400_000;

/**
 * Whether a trip that tracks itself should start on its own today.
 *
 * A trip you drive or take the train to IS the getting there: a roadtrip or an
 * interrail begins the moment you pull off your own street, and waiting for
 * the first hotel would lose the best day of it. So those start as they always
 * did, on the day the trip begins.
 *
 * A trip that opens with a flight is the opposite. Its first hours are a
 * departure hall and then ten kilometres of air, where a phone reports fixes
 * hundreds of kilometres apart and the route comes out as a scribble across
 * Europe. There is no way to know from a calendar when you landed, so it is
 * not guessed: that trip asks instead, and you start it when you are there.
 *
 * A trip with no plan at all has nothing to read, and starts.
 */
async function flightFirst(trip: Trip): Promise<boolean> {
  try {
    const stops = await api<
      { travelMode: string; parentStopId?: string | null; orderIndex: number }[]
    >(`/trips/${trip.id}/stops`);
    const route = stops
      .filter((s) => !s.parentStopId)
      .sort((a, b) => a.orderIndex - b.orderIndex);
    return route[0]?.travelMode === 'FLIGHT';
  } catch {
    return false;
  }
}

/**
 * Native-only nudge: when a trip is active (or starts within a day) and you
 * aren't tracking it yet, offer to start. Dismissable per trip.
 */
export function TrackingPrompt() {
  const { user } = useAuth();
  const { pathname } = useLocation();
  const [trip, setTrip] = useState<Trip | null>(null);
  const [leaving, setLeaving] = useState(false);
  const [tracker, setTracker] = useState<TrackerState>({
    tripId: null,
    buffered: 0,
    lastError: null,
    lastFix: null,
    lastStatus: null,
  });

  useEffect(() => onTrackerChange(setTracker), []);

  useEffect(() => {
    if (!isNative()) return;
    api<Trip[]>('/trips')
      .then((trips) => {
        const now = Date.now();
        const active = trips.find((t) => {
          const start = startOfFirstDay(t.startDate);
          const end = endOfLastDay(t.endDate);
          return now >= start - DAY && now <= end;
        });
        if (!active) return;
        // Guests / members without tracking permission are never nudged.
        const me = active.members.find((m) => m.userId === user?.id);
        const canTrack = !!me && (me.role === 'OWNER' || (me.role === 'MEMBER' && me.canTrack));
        if (!canTrack) return;
        // autoTrack trips start silently once begun; others show the prompt.
        if (active.autoTrack && now >= startOfFirstDay(active.startDate)) {
          // Pressing Stop is a choice that has to outlast the next launch.
          if (wasStoppedByUser(active.id)) return;
          void flightFirst(active).then((flying) => {
            // Flown to: ask rather than track an aeroplane. Driven or by rail:
            // the journey out is the trip, so it starts itself.
            if (flying) setTrip(active);
            else void startTracking(active.id);
          });
        } else {
          setTrip(active);
        }
      })
      .catch(() => undefined);
  }, [user?.id]);

  if (!trip || tracker.tripId === trip.id) return null;
  if (localStorage.getItem(DISMISS_KEY) === trip.id) return null;
  // It is an offer about the trip list you are looking at. Open a trip, the
  // planner or the settings and it has nothing to say there — it used to
  // follow you around the whole app.
  if (pathname !== '/') return null;

  // It slid up on arrival and then simply ceased to exist on Later. It leaves
  // the way it came now, which is also what says the tap was registered.
  const dismiss = () => {
    localStorage.setItem(DISMISS_KEY, trip.id);
    setLeaving(true);
    window.setTimeout(() => {
      setTrip(null);
      setLeaving(false);
    }, 240);
  };

  return (
    <div className={`track-prompt ${leaving ? 'leaving' : ''}`}>
      <div>
        {tr('ui.trackingPrompt.question', { b: (s) => <strong>{s}</strong> }, { title: inSentence(trip.title) })}
      </div>
      <div className="track-prompt-actions">
        <button onClick={dismiss}>{t('ui.trackingPrompt.later')}</button>
        <button
          className="primary"
          onClick={() => {
            // Leaves the same way "Later" does; it used to blink out the
            // moment the tracker reported the trip as its own.
            setLeaving(true);
            clearStoppedByUser(trip.id);
            void startTracking(trip.id);
          }}
        >
          {t('ui.trackingPrompt.start')}
        </button>
      </div>
    </div>
  );
}
