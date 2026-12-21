import { useMemo, useState } from 'react';
import type { MediaItem } from '../api/types';
import { colorForUser, formatPhotoDay } from '../lib/colors';
import { GRID_ZOOM_PREVIEW, useGridZoom } from '../lib/gridZoom';
import { SmartImage } from './SmartImage';
import { DayNote, TripNote } from './DayNote';
import { Icon } from './Icon';
import { CommentFlag, DayComments, PhotoCommentsAdapter } from './PhotoComments';
import { ReactionBadge } from './PhotoReactions';
import { StoryFlag } from './PhotoStory';
import { isPanorama, PhotoGrid } from './PhotoGrid';
import { jumpToDay, StopJump } from './StopJump';
import { NewestButton } from './NewestButton';
import { WeatherBadge } from './WeatherBadge';
import './timeline.css';
import { Flag } from './Flag';
import { t } from '../i18n';
import { photoDay } from '../lib/photoDay';
import { inSentence } from '../lib/nameLimits';

export interface TimelineStop {
  name: string;
  countryCode: string | null;
  latitude: number | null;
  longitude: number | null;
  arrivalDate: string;
  departureDate: string;
  /** Set on a day trip: a place you visited, not a stop on the route. */
  parentStopId?: string | null;
  /** The photo the trip's organiser picked as this stop's face, if any. */
  coverMediaId?: string | null;
}

interface TimelineProps {
  media: MediaItem[];
  visibleUsers: Set<string>;
  onPhotoClick?: (item: MediaItem) => void;
  /** Comments per photo id; a photo with any wears a flag. */
  commentCounts?: Map<string, unknown[]>;
  /** The flag opens the photo on its comments. */
  onCommentsClick?: (item: MediaItem) => void;
  /** Comments on the days' stories: a "Reageer" under each one. */
  dayComments?: PhotoCommentsAdapter;
  /** A day whose comments start open (a link to that day). */
  openDay?: string | null;
  /** Likes per photo, for the badge on the grid. */
  reactionSummary?: (mediaId: string) => { kind: string; count: number }[];
  /** Owner-color dot only makes sense with multiple travellers. */
  showOwner?: boolean;
  notes?: TripNote[];
  canEditNotes?: boolean;
  /** Whose trip this is when it isn't yours — changes what "empty" means. */
  emptyOwnerName?: string | null;
  /** The photos could not be read: the page says so above, so nothing here that there are none. */
  unread?: boolean;
  ownUserId?: string;
  onSaveNote?: (day: string, body: string) => Promise<void>;
  onDeleteNote?: (noteId: string) => Promise<void>;
  stops?: TimelineStop[];
  /** The trip is on today: a button straight to the newest photos stands at the top. */
  underWay?: boolean;
}

export function Timeline({
  media,
  visibleUsers,
  onPhotoClick,
  commentCounts,
  onCommentsClick,
  dayComments,
  openDay,
  reactionSummary,
  showOwner = false,
  notes = [],
  canEditNotes = false,
  emptyOwnerName,
  unread = false,
  ownUserId,
  onSaveNote,
  onDeleteNote,
  stops = [],
  underWay = false,
}: TimelineProps) {
  // Pinched in far enough, every photo wants the sharper rendition a panorama gets.
  const sharp = useGridZoom() >= GRID_ZOOM_PREVIEW;
  // Resolve a day's location: prefer the planned stop covering that day,
  // else the coordinates of the first photo taken that day.
  const locationForDay = (day: string, dayMedia: MediaItem[]) => {
    // Every stop that covers this day, in order. A day trip is stored with zero
    // nights (arrival == departure), so it has to be matched on its arrival day
    // as well — otherwise its photos end up labelled with the city you slept in.
    const onDay = stops.filter((s) => {
      const from = s.arrivalDate.slice(0, 10);
      const to = s.departureDate.slice(0, 10);
      return day === from || (day > from && day < to);
    });
    const located = onDay.filter((s) => s.latitude !== null && s.longitude !== null);
    if (located.length > 0) {
      const last = located[located.length - 1]!;
      return {
        // "Gränna · Stockholm" when you passed through somewhere that day.
        name: located.map((s) => s.name).join(' · '),
        countryCode: last.countryCode,
        lat: last.latitude!,
        lon: last.longitude!,
      };
    }
    const withGps = dayMedia.find((m) => m.latitude !== null && m.longitude !== null);
    if (withGps) {
      return { name: null, countryCode: null, lat: withGps.latitude!, lon: withGps.longitude! };
    }
    return null;
  };
  const days = useMemo(() => {
    const groups = new Map<string, MediaItem[]>();
    for (const item of media) {
      if (!visibleUsers.has(item.userId)) continue;
      const day = photoDay(item);
      const list = groups.get(day) ?? [];
      list.push(item);
      groups.set(day, list);
    }
    // Days that only have a note (no photos) still deserve a section.
    for (const note of notes) {
      if (!groups.has(note.day)) groups.set(note.day, []);
    }
    return [...groups.entries()].sort(([a], [b]) => a.localeCompare(b));
  }, [media, visibleUsers, notes]);

  // A colour dot per photo says whose it is. With one contributor it says the
  // same thing on every photo, so it says nothing — the trip can have five
  // members and still only one of them ever pointed a camera.
  const manyOwners = useMemo(() => {
    const owners = new Set<string>();
    for (const item of media) {
      if (!visibleUsers.has(item.userId)) continue;
      owners.add(item.userId);
      if (owners.size > 1) return true;
    }
    return false;
  }, [media, visibleUsers]);

  const notesByDay = useMemo(() => {
    const map = new Map<string, TripNote[]>();
    for (const note of notes) {
      map.set(note.day, [...(map.get(note.day) ?? []), note]);
    }
    return map;
  }, [notes]);

  const [editingDay, setEditingDay] = useState<string | null>(null);

  // While the trip is on: straight to the newest photos (Mark). With every photo on one day that day already stands at
  // the top, and a button to it would go nowhere. The timeline itself keeps running from the first day to the last.
  const newest = useMemo(() => {
    const withPhotos = underWay ? days.filter(([, items]) => items.length > 0) : [];
    return withPhotos.length > 1 ? withPhotos.slice(-3).flatMap(([, items]) => items) : [];
  }, [underWay, days]);

  if (days.length === 0) {
    if (unread) return null;
    return (
      <p className="muted timeline-empty">
        {emptyOwnerName
          ? // Not your trip: connecting your own Immich would not fill it, and
            // telling a guest to do so was an instruction they cannot follow.
            t('trip.timeline.emptyOther', { name: inSentence(emptyOwnerName) })
          : t('trip.timeline.empty')}
      </p>
    );
  }

  return (
    <>
      {newest.length > 0 && (
        <NewestButton
          className="in-timeline"
          photos={newest}
          renderFace={(id) => (
            <SmartImage candidates={[`/media/${id}/thumbnail?size=thumbnail`, `/media/${id}/thumbnail`]} eager />
          )}
          onGo={(day) => jumpToDay(day)}
        />
      )}
      {/* Straight to a city, without scrolling three months to find it. */}
      <StopJump
        stops={stops}
        days={days.map(([day]) => day)}
        media={media}
        renderThumb={(id, onMissing) => (
          <SmartImage
            candidates={[`/media/${id}/thumbnail?size=thumbnail`, `/media/${id}/thumbnail`]}
            className="stop-jump-smart"
            eager
            onMissing={onMissing}
          />
        )}
      />
      <div className="timeline">
      {days.map(([day, items]) => {
        const loc = locationForDay(day, items);
        return (
        // The day and its place are written onto the section so the fast-scroll
        // grip can say where the list is without knowing anything about the
        // timeline.
        <section
          key={day}
          className="timeline-day"
          data-day={day}
          data-place={loc?.name ?? undefined}
        >
          <h3>
            <span className="timeline-dot" />
            {/* The day and its place as one block, and the pencil beside the whole block, centred on it. */}
            <span className="timeline-day-head">
            <span className="timeline-day-label">
              <span className="timeline-day-top">{formatPhotoDay(day)}</span>
              {loc && (
                <span className="timeline-day-meta">
                  {loc.name && (
                    <span className="timeline-place">
                      <Flag code={loc.countryCode} size={15} /> {loc.name}
                    </span>
                  )}
                  <WeatherBadge lat={loc.lat} lon={loc.lon} day={day} />
                </span>
              )}
            </span>
            {/* A day without a story yet: the app's own pencil starts one. */}
            {canEditNotes && onSaveNote && editingDay !== day && !(notesByDay.get(day)?.length) && (
              <button
                type="button"
                className="timeline-note-add"
                aria-label={t('trip.note.write')}
                title={t('trip.note.write')}
                onClick={() => setEditingDay(day)}
              >
                <Icon name="pencil" size={15} />
              </button>
            )}
            </span>
          </h3>

          {((notesByDay.get(day)?.length ?? 0) > 0 || editingDay === day) &&
            onSaveNote &&
            onDeleteNote && (
              <DayNote
                day={day}
                notes={notesByDay.get(day) ?? []}
                canEdit={canEditNotes}
                ownUserId={ownUserId}
                startEditing={editingDay === day}
                onEditDone={() => setEditingDay((d) => (d === day ? null : d))}
                onSave={onSaveNote}
                onDelete={onDeleteNote}
              />
            )}
          {/* Comments on the day's story, from home and from the trip. */}
          {dayComments && (notesByDay.get(day)?.length ?? 0) > 0 && editingDay !== day && (
            <DayComments day={day} adapter={dayComments} startOpen={openDay === day} />
          )}
          {/* Justified rows rather than a grid of squares: a portrait stays a
              portrait and a panorama stays wide, the way the photos were taken. */}
          <PhotoGrid items={items} className="timeline-grid">
            {(item) => (
              <figure
                data-media-id={item.id}
                className="timeline-photo"
                onClick={() => onPhotoClick?.(item)}
                role={onPhotoClick ? 'button' : undefined}
              >
                {/* A panorama runs the full width of the screen, so it gets
                    the preview, with the small one held up in front until that
                    arrives. Cached or quick: there at once; slow: fades in. A
                    size that fails falls back to the other one. */}
                <SmartImage
                  candidates={
                    sharp || isPanorama(item)
                      ? [`/media/${item.id}/thumbnail`, `/media/${item.id}/thumbnail?size=thumbnail`]
                      : [`/media/${item.id}/thumbnail?size=thumbnail`, `/media/${item.id}/thumbnail`]
                  }
                  progressive={sharp || isPanorama(item)}
                  className="timeline-img"
                />
                {/* Top right, side by side: liked, and talked about. The owner's
                    dot keeps its own corner and the flags line up beside it. */}
                <span className={`photo-flags ${showOwner && manyOwners ? 'beside-owner' : ''}`}>
                  <StoryFlag caption={item.caption} />
                  {reactionSummary && <ReactionBadge summary={reactionSummary(item.id)} />}
                  <CommentFlag
                    count={commentCounts?.get(item.id)?.length ?? 0}
                    onOpen={() => onCommentsClick?.(item)}
                  />
                </span>
                {showOwner && manyOwners && (
                  <span
                    className="timeline-owner"
                    style={{ background: colorForUser(item.userId) }}
                  />
                )}
                {item.assetType === 'VIDEO' && (
                  <span className="timeline-video">
                    <Icon name="play" size={22} />
                  </span>
                )}
              </figure>
            )}
          </PhotoGrid>
        </section>
        );
      })}
      </div>
    </>
  );
}
