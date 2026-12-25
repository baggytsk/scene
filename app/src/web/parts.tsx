import type { ReactNode } from 'react';
import { messageOf } from '../api/errors';
import type { ClubSummary } from '../club/api';
import { GENRES, REGIONS } from '../club/codes';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { useScrapEvent, type EventCard as Event } from '../event/api';
import { kindsLabel } from '../event/codes';
import { areaOf, badgesOf } from '../event/sections';
import { cardWhen } from '../event/when';
import { dayLabel } from '../reservation/seoul';
import { toast } from './dialog';
import { Go } from './Go';
import { Icon } from './Icon';

type Heading = 'h2' | 'h3';

/** 목록 카드: 포스터, 배지 둘까지, 행사명, 형식, 일시, 장소. 가격은 상세에서 본다. 휴대폰 너비에서는 앱처럼 얇은 줄이 된다. 포스터가 없으면 배지부터 시작한다 */
export function EventCard({ event: e, applied = false, scrapped, eager, as: H = 'h3' }: { event: Event; applied?: boolean; /** 없으면 스크랩 버튼을 그리지 않는다 */ scrapped?: boolean; eager?: boolean; as?: Heading }) {
  const badges = badgesOf(e, applied);
  return (
    <article className="card">
      <Go className="card-link" href={`/events/${e.eventId}`}>
        {e.posterThumbnailUrl ? <img className="poster" src={e.posterThumbnailUrl} alt="" loading={eager ? 'eager' : 'lazy'} decoding="async" /> : <span className="poster none" aria-hidden />}
        <div className="card-body">
          {badges.length ? (
            <div className="badges">
              {badges.map((b) => (
                <span key={b.label} className={b.strong ? 'badge strong' : 'badge'}>
                  {b.label}
                </span>
              ))}
            </div>
          ) : null}
          <H className="card-title">{e.title}</H>
          <p className="card-format">{e.source?.details?.format ?? kindsLabel(e.kinds)}</p>
          <p className="card-line">
            <Icon name="events" size={17} />
            <span>{cardWhen(e)}</span>
          </p>
          <p className="card-line">
            <Icon name="place" size={17} />
            <span>
              {areaOf(e, REGIONS[e.region])} <span className="venue">{e.placeName}</span>
            </span>
          </p>
        </div>
      </Go>
      {scrapped === undefined ? null : <ScrapButton event={e} on={scrapped} />}
    </article>
  );
}

/** 로그인하지 않았으면 로그인하고 돌아온다. 취소된 행사는 빼기만 한다 */
function ScrapButton({ event: e, on }: { event: Event; on: boolean }) {
  const me = useMe();
  const scrap = useScrapEvent();
  if (e.status === 'CANCELED' && !on) return null;
  const toggle = () => (me.data ? scrap.mutate({ eventId: e.eventId, on: !on, card: e }, { onError: (error) => toast(messageOf(error)) }) : loginThenReturn(window.location.pathname + window.location.search));
  return (
    <button className="iconbtn card-scrap" type="button" aria-pressed={on} aria-label={`${e.title} 스크랩`} onClick={toggle}>
      <Icon name="scrap" filled={on} />
    </button>
  );
}

export function EventGrid({ children, busy }: { children: ReactNode; busy?: boolean }) {
  return (
    <div className="grid" aria-busy={busy}>
      {children}
    </div>
  );
}

/** 동아리 카드 */
export function ClubCard({ club: c, as: H = 'h3' }: { club: ClubSummary; as?: Heading }) {
  return (
    <Go className="club-card" href={`/clubs/${c.clubId}`}>
      <div className="club-top">
        <Avatar url={c.coverPhoto?.thumbUrl} name={c.name} />
        <div>
          <H>{c.name}</H>
          <p>{`${c.school?.name ?? REGIONS[c.region]}, 부원 ${c.memberCount.toLocaleString('ko-KR')}명`}</p>
        </div>
      </div>
      {c.recruiting ? null : <p className="status">모집 마감</p>}
      {c.intro ? <p className="desc">{c.intro}</p> : null}
      {c.genres.length ? (
        <div className="tags">
          {c.genres.slice(0, 4).map((g) => (
            <span key={g} className="tag">
              {GENRES[g]}
            </span>
          ))}
        </div>
      ) : null}
    </Go>
  );
}

export function Avatar({ url, name }: { url?: string; name: string }) {
  return url ? <img className="avatar" src={url} alt="" loading="lazy" /> : <span className="avatar">{[...name][0]}</span>;
}

/** 날짜 칸: 16 / 1월 토 */
export function DateBlock({ date }: { date: string }) {
  const [month, , weekday] = dayLabel(date).split(' ');
  return (
    <span className="date-block">
      <b>{Number(date.slice(8))}</b>
      <span>{`${month} ${weekday[0]}`}</span>
    </span>
  );
}

export function SectionHead({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="section-head">
      <h2>{title}</h2>
      {children}
    </div>
  );
}

export function Empty({ title, children, action, as: H = 'h2' }: { title: string; children?: ReactNode; action?: ReactNode; as?: Heading }) {
  return (
    <div className="empty">
      <H>{title}</H>
      {children ? <p>{children}</p> : null}
      {action}
    </div>
  );
}

export function Failed({ title = '불러오지 못했어요', error, onRetry, as }: { title?: string; error: unknown; onRetry: () => void; as?: Heading }) {
  return (
    <Empty
      as={as}
      title={title}
      action={
        <button className="secondary" type="button" onClick={onRetry}>
          다시 불러오기
        </button>
      }
    >
      {messageOf(error)}
    </Empty>
  );
}

/** 카드 자리 */
export function CardsLoading({ count = 6 }: { count?: number }) {
  return (
    <div className="grid" role="status" aria-label="행사를 불러오고 있어요">
      {Array.from({ length: count }, (_, i) => (
        <div key={i} className="card">
          <div className="poster skeleton" />
          <div className="card-body">
            <div className="skeleton line" />
            <div className="skeleton line short" />
          </div>
        </div>
      ))}
    </div>
  );
}

export function Loading({ what = '화면을' }: { what?: string }) {
  return (
    <div role="status" aria-label={`${what} 불러오고 있어요`}>
      <div className="skeleton line" />
      <div className="skeleton line short" />
      <div className="skeleton line" />
    </div>
  );
}
