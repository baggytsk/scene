import type { ReactNode } from 'react';
import { messageOf } from '../api/errors';
import type { ClubSummary } from '../club/api';
import { clubGenreLabels, REGIONS } from '../club/codes';
import type { EventCard as Event } from '../event/api';
import { kindsLabel } from '../event/codes';
import { marksOf, type Mark } from '../event/display';
import { areaOf } from '../event/sections';
import { cardWhen } from '../event/when';
import { dayLabel } from '../reservation/seoul';
import { Go } from './Go';
import { Icon } from './Icon';

type Heading = 'h2' | 'h3';

/** 상태 색: 초록은 신청 가능, 주황은 마감 D-1부터 D-3까지, 빨강은 오늘 마감만 */
function badgeTone({ label, tone }: Mark): string {
  if (tone === 'mark' || label === '원데이 신청 가능' || /^현장 .*가능$/.test(label)) return 'applied';
  if (tone === 'hot' && label.startsWith('오늘')) return 'urgent';
  const left = /D-(\d+)/.exec(label)?.[1];
  return left && Number(left) <= 3 ? 'soon' : 'soft';
}

/** 목록 카드: 포스터, 배지 둘까지, 행사명, 형식, 일시, 장소. 가격은 상세에서 본다. 스크랩은 한 것만 표시하고 켜고 끄기는 상세에서 한다 */
export function EventCard({ event: e, applied = false, scrapped, eager, as: H = 'h3' }: { event: Event; applied?: boolean; scrapped?: boolean; eager?: boolean; as?: Heading }) {
  const badges = marksOf(e, applied);
  return (
    <article className="card">
      <Go className="card-link" href={`/events/${e.eventId}`}>
        {e.posterThumbnailUrl ? <img className="poster" src={e.posterThumbnailUrl} alt="" loading={eager ? 'eager' : 'lazy'} decoding="async" /> : <span className="poster none" aria-hidden />}
        <div className="card-body">
          {badges.length ? (
            <div className="badges">
              {badges.map((b) => (
                <span key={b.label} className={`badge ${badgeTone(b)}`}>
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
          {scrapped ? (
            <span className="card-scrap-mark" role="img" aria-label="스크랩했어요">
              <Icon name="scrap" filled />
            </span>
          ) : null}
        </div>
      </Go>
    </article>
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
      {c.recruiting ? (
        <p className="status recruiting">
          <span className="badge applied">모집 중</span>
        </p>
      ) : null}
      {c.intro ? <p className="desc">{c.intro}</p> : null}
      {clubGenreLabels(c).length ? (
        <div className="tags">
          {clubGenreLabels(c).map((g) => (
            <span key={g} className="tag">
              {g}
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

export function Empty({ title, children, action, icon, as: H = 'h2' }: { title: string; children?: ReactNode; action?: ReactNode; /** 제목 위 아이콘 이름 (web/Icon) */ icon?: Parameters<typeof Icon>[0]['name']; as?: Heading }) {
  return (
    <div className="state">
      {icon ? (
        <span className="state-ic" aria-hidden>
          <Icon name={icon} size={24} />
        </span>
      ) : null}
      <H>{title}</H>
      {children ? <p>{children}</p> : null}
      {action ? <div className="btnrow">{action}</div> : null}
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
export function CardsLoading({ what = '행사를', count = 6 }: { what?: string; count?: number }) {
  return (
    <div className="grid" role="status" aria-label={`${what} 불러오고 있어요`}>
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

/** 목록 자리: 동그란 그림과 두 줄 */
export function ListLoading({ what = '목록을', count = 4 }: { what?: string; count?: number }) {
  return (
    <div role="status" aria-label={`${what} 불러오고 있어요`}>
      {Array.from({ length: count }, (_, i) => (
        <div key={i} className="skeleton-row">
          <div className="skeleton circle" />
          <div style={{ flex: 1 }}>
            <div className="skeleton line" style={{ marginTop: 0 }} />
            <div className="skeleton line short" />
          </div>
        </div>
      ))}
    </div>
  );
}
