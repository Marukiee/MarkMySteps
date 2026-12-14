import { useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { api } from '../api/client';
import { Avatar } from '../components/Avatar';
import { Icon } from '../components/Icon';
import {
  CountryPanel,
  RecentTrips,
  StatGrid,
  StatsListKind,
  TravelStats,
} from '../components/TravelStatsView';
import { StatsListSheet } from '../components/StatsListSheet';
import { t } from '../i18n';
import './friends.css';

/**
 * One travel companion's numbers, on a page of their own.
 *
 * A sheet was the first version of this and it was the wrong shape: there is a
 * globe, a grid and a list of trips in here, which is a page's worth of things
 * to look at, and every one of those trips is a link that has to leave. A page
 * can be linked to, gets a back button for free, and does not have to decide
 * what to do when you tap through it.
 */
export function TravellerPage() {
  const { userId } = useParams<{ userId: string }>();
  const navigate = useNavigate();
  const [stats, setStats] = useState<TravelStats | null>(null);
  const [error, setError] = useState<string | null>(null);
  /** Which number's list is open over the page. */
  const [list, setList] = useState<StatsListKind | null>(null);

  useEffect(() => {
    if (!userId) return;
    setStats(null);
    setError(null);
    api<TravelStats>(`/users/${userId}/stats`)
      .then(setStats)
      .catch(() => setError(t('social.traveller.notFound')));
  }, [userId]);

  return (
    <main className="page fade-in traveller-page">
      <button type="button" className="traveller-back" onClick={() => navigate(-1)}>
        <Icon name="chevron-right" size={16} />
        {t('common.back')}
      </button>

      {error && <p className="error-text">{error}</p>}

      <header className="traveller-head">
        {/* The box is there before the photo is: an <img> carries a baseline
            where the initial-letter stand-in does not, so the header grew by a
            few pixels the moment the picture landed and shoved the page down. */}
        <div className={`traveller-avatar ${stats ? 'ready' : ''}`}>
          <Avatar
            userId={userId ?? ''}
            displayName={stats?.user.displayName ?? '?'}
            hasAvatar={stats?.user.hasAvatar ?? false}
            size={76}
          />
        </div>
        <h1>{stats?.user.displayName ?? ' '}</h1>
        <span className="muted traveller-handle">{stats ? `@${stats.user.username}` : ' '}</span>
        {/* Holds its line whether or not there is a chip to put in it, so the
            page below does not jump when the numbers land. */}
        <div className="traveller-chips">
          {!!stats?.sharedTrips && (
            <span className="traveller-shared">
              {t('social.traveller.together', { count: stats.sharedTrips })}
            </span>
          )}
          {!!stats?.ongoing && (
            <span className="stats-ongoing">
              <Icon name="logo" size={13} strokeWidth={2.2} />
              <span className="ongoing-label">{t('social.ongoing', { count: stats.ongoing })}</span>
            </span>
          )}
        </div>
      </header>

      {!error && (
        <>
          <section className="card traveller-body">
            <StatGrid stats={stats} onOpen={setList} />
            <CountryPanel countries={stats?.countries ?? null} />
          </section>
          {/* Out on the page rather than inside the panel: it is a list of
              places to go, like the travellers list, not another statistic. */}
          {stats && <RecentTrips trips={stats.recent} who={stats.user.displayName} />}
          {list && stats?.lists && (
            <StatsListSheet kind={list} lists={stats.lists} onClose={() => setList(null)} />
          )}
        </>
      )}
    </main>
  );
}
