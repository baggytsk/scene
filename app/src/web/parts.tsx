import type { ReactNode } from 'react';
import { messageOf } from '../api/errors';
import type { ClubSummary } from '../club/api';
import { GENRES, REGIONS } from '../club/codes';
import type { EventCard as Event } from '../event/api';
import { EVENT_KINDS, type EventKind } from '../event/codes';
import { dayLabel } from '../reservation/seoul';
import { placeLine, priceLine, statusLine, whenLine } from './format';
import { Go, Out } from './Go';

type Heading = 'h2' | 'h3';

/** 포스터 자리(4:5). 사진이 없으면 형태와 제목을 적는다 */
export function Poster({ url, title, kind, eager }: { url?: string; title: string; kind: EventKind; eager?: boolean }) {
  if (url) {
    return (
      <div className="poster photo">
        <img src={url} alt={`${title} 포스터`} loading={eager ? 'eager' : 'lazy'} decoding="async" />
      </div>
    );
  }
  return (
    <div className={`poster ${['', 'mid', 'light'][title.length % 3]}`} aria-hidden>
      <small>{EVENT_KINDS[kind]}</small>
      <strong>{title}</strong>
    </div>
  );
}

/** 행사 카드. 모은 행사는 포스터와 함께 출처 링크를 붙인다 */
export function EventCard({ event: e, applied = false, eager, as: H = 'h3' }: { event: Event; applied?: boolean; eager?: boolean; as?: Heading }) {
  const status = statusLine(e, applied);
  return (
    <article className="card">
      <Go className="card-link" href={`/events/${e.eventId}`}>
        <Poster url={e.posterThumbnailUrl} title={e.title} kind={e.kind} eager={eager} />
        {status ? <p className="status">{status}</p> : null}
        <H className="card-title">{e.title}</H>
        <p className="meta">
          {whenLine(e)}
          <span className="venue">{placeLine(e)}</span>
        </p>
        <p className="price">{priceLine(e)}</p>
      </Go>
      <p className="source-line">{applyLine(e, applied)}</p>
    </article>
  );
}

function applyLine(e: Event, applied: boolean): ReactNode {
  if (e.source) {
    return (
      <>
        출처: {e.source.url ? <Out href={e.source.url}>주최자 게시물</Out> : '주최자 게시물'}
        {e.applyClosed ? '' : ', 신청은 원본에서 해요'}
      </>
    );
  }
  if (e.applyMethod === 'ONSITE') return '신청은 현장에서 받아요';
  if (e.applyMethod === 'EXTERNAL') return '신청은 주최자 페이지에서 해요';
  if (applied) return 'SCENE에서 신청한 행사예요';
  return e.applyClosed ? 'SCENE에서 신청을 받은 행사예요' : 'SCENE에서 신청할 수 있어요';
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
          <div className="skeleton line" />
          <div className="skeleton line short" />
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
