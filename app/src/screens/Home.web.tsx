import { useMe, type Me } from '../auth/session';
import { loginThenReturn } from '../auth/returnTo';
import { useClubSearch, useMyClubs } from '../club/api';
import { newPostsText, roleOf } from '../club/members';
import { useAppliedEvents, useAppliedStatus, useEventList, type EventCard as Event } from '../event/api';
import { NO_FILTER, withTab } from '../event/filter';
import { daysOf } from '../event/when';
import { useMyReservations } from '../reservation/api';
import { useShortcut } from '../reservation/useShortcut';
import { STATUSES } from '../reservation/codes';
import { addDays, rangeLabel, seoulDate, timeLabel, todaySeoul } from '../reservation/seoul';
import { clock, fullDay } from '../web/format';
import { Go } from '../web/Go';
import { Page } from '../web/Page';
import { Avatar, CardsLoading, ClubCard, DateBlock, Empty, EventCard, EventGrid, Failed, Loading, SectionHead } from '../web/parts';

/** 3열 · 2열 어느 쪽에서도 줄이 꽉 차는 수 */
/** 매주 하는 수업이 늘 맨 위에 오지 않게 행사만 */
const EVENTS = withTab(NO_FILTER, 'event');
const CARDS = 6;
const MAX_PLANS = 4;

export default function Home() {
  const me = useMe();
  return <Page title="홈">{me.isPending ? <Loading /> : me.data ? <MemberHome me={me.data} /> : <GuestHome />}</Page>;
}

function GuestHome() {
  const events = useEventList(todaySeoul(), EVENTS, true).data?.pages[0]?.total;
  const clubs = useClubSearch({ q: '' });
  const first = clubs.data?.pages[0];
  return (
    <>
      <div className="guest-hero">
        <div>
          <h1>이번 주 대학 스트릿댄스 행사부터 봐요</h1>
          <p>행사와 동아리는 로그인 없이 둘러봐요. 신청, 가입, 댓글은 로그인 뒤에 할 수 있어요.</p>
          <div className="guest-actions">
            <Go className="primary" href="/events" how="navigate">
              행사 둘러보기
            </Go>
            <button className="secondary" type="button" onClick={() => loginThenReturn('/home')}>
              로그인하기
            </button>
          </div>
        </div>
        <dl className="guest-counts">
          <div>
            <dt>지금 볼 수 있는 행사</dt>
            <dd>{events == null ? null : `${events.toLocaleString('ko-KR')}개`}</dd>
          </div>
          <div>
            <dt>지금 볼 수 있는 동아리</dt>
            <dd>{first?.total == null ? null : `${first.total.toLocaleString('ko-KR')}개`}</dd>
          </div>
        </dl>
      </div>
      <SoonEvents />
      {first?.items.length ? (
        <section className="section">
          <SectionHead title="동아리">
            <Go className="textbtn" href="/clubs">
              모두 보기
            </Go>
          </SectionHead>
          <div className="club-grid">
            {first.items.slice(0, 4).map((c) => (
              <ClubCard key={c.clubId} club={c} />
            ))}
          </div>
        </section>
      ) : null}
    </>
  );
}

/** 오늘 이후 행사 몇 개 */
function SoonEvents({ applied }: { applied?: Set<string> }) {
  const list = useEventList(todaySeoul(), EVENTS, true);
  const now = Date.now();
  const items = (list.data?.pages[0]?.items ?? []).filter((e: Event) => e.status === 'PUBLISHED' && Date.parse(e.endsAt) > now).slice(0, CARDS);
  return (
    <section className="section">
      <SectionHead title="다가오는 행사">
        <Go className="textbtn" href="/events" how="navigate">
          모두 보기
        </Go>
      </SectionHead>
      {list.isPending ? (
        <CardsLoading />
      ) : list.isError ? (
        <Failed title="행사를 불러오지 못했어요" error={list.error} onRetry={() => void list.refetch()} as="h3" />
      ) : items.length ? (
        <EventGrid>
          {items.map((e, i) => (
            <EventCard key={e.eventId} event={e} applied={applied?.has(e.eventId)} eager={i < 3} />
          ))}
        </EventGrid>
      ) : (
        <Empty as="h3" title="아직 다가오는 행사가 없어요" />
      )}
    </section>
  );
}

type Plan = { key: string; date: string; time: string; title: string; when: string; place: string; state: string; href: string; event: boolean };

/** 신청한 행사와 연습 예약을 시간 순서로 */
function usePlans(signedIn: boolean) {
  const applied = useAppliedEvents(signedIn).filter((e) => e.status === 'PUBLISHED');
  const status = useAppliedStatus(signedIn);
  const reservations = useMyReservations(signedIn);
  const today = todaySeoul();
  const plans: Plan[] = [
    ...applied.map((e) => ({
      key: e.eventId,
      // 매주 하는 수업은 다음 수업 날
      date: (e.weekly && daysOf(e, today, addDays(today, 7))[0]) ?? seoulDate(e.startsAt),
      time: clock(e) ?? '시간 미정',
      title: e.title,
      when: clock(e) ?? '시간 미정',
      place: e.placeName,
      state: '신청했어요',
      href: `/events/${e.eventId}`,
      event: true,
    })),
    ...(reservations.data?.items ?? []).map(({ reservation: r, club, resourceName }) => ({
      key: r.reservationId,
      date: seoulDate(r.startsAt),
      time: timeLabel(r.startsAt),
      title: r.memo || '연습실 예약',
      when: rangeLabel(r.startsAt, r.endsAt),
      place: `${club.name} ${resourceName}`,
      state: r.status === 'CONFIRMED' ? '예약 확정' : STATUSES.PENDING,
      href: `/clubs/${club.clubId}/reservations/${r.reservationId}`,
      event: false,
    })),
  ].sort((a, b) => a.date.localeCompare(b.date) || a.time.localeCompare(b.time));
  return {
    plans,
    applied,
    loading: (reservations.isPending && signedIn) || status.loading,
    failed: (reservations.isError && !reservations.data) || status.failed,
    retry: () => {
      if (reservations.isError) void reservations.refetch();
      if (status.failed) status.retry();
    },
  };
}

function MemberHome({ me }: { me: Me }) {
  const signedIn = me.status === 'ACTIVE';
  const { plans, applied, loading, failed, retry } = usePlans(signedIn);
  const clubs = useMyClubs(signedIn).data?.items?.filter((c) => c.status === 'ACTIVE') ?? [];
  const shortcut = useShortcut(clubs).target;
  const today = plans.find((p) => p.date === todaySeoul());
  return (
    <>
      <div className="sec-head">
        <h1>홈</h1>
      </div>
      <div className="home-grid">
        <div className="today-card">
          <small>{`오늘, ${fullDay(todaySeoul())}`}</small>
          {today ? (
            <>
              <h2>{today.title}</h2>
              <p>
                {`${today.when}, ${today.place}`}
                <br />
                {today.event ? '신청한 행사예요.' : today.state}
              </p>
              <div className="guest-actions">
                <Go className="primary" href={today.href}>
                  {today.event ? '행사 보기' : '예약 보기'}
                </Go>
              </div>
            </>
          ) : failed ? (
            <>
              <h2>오늘 일정을 불러오지 못했어요</h2>
              <div className="guest-actions">
                <button type="button" className="primary" onClick={retry}>
                  다시 시도
                </button>
              </div>
            </>
          ) : loading ? (
            <h2>일정을 불러오고 있어요</h2>
          ) : (
            <>
              <h2>오늘 일정이 없어요</h2>
              <p>가까운 행사와 연습을 골라 보세요.</p>
              <div className="guest-actions">
                <Go className="primary" href="/events" how="navigate">
                  행사 둘러보기
                </Go>
                {shortcut ? (
                  <Go className="secondary" href={shortcut.href}>
                    연습실 예약하기
                  </Go>
                ) : null}
              </div>
            </>
          )}
        </div>
        <div className="panel">
          <h2>다가오는 일정</h2>
          {plans.slice(0, MAX_PLANS).map((p) => (
            <Go key={p.key} className="list-row" href={p.href}>
              <DateBlock date={p.date} />
              <span className="row-main">
                <b>{p.title}</b>
                <span>{`${p.time}, ${p.place}, ${p.state}`}</span>
              </span>
            </Go>
          ))}
          {plans.length || loading || failed ? null : <p className="meta">신청한 행사와 연습 예약이 여기에 보여요</p>}
          <Go className="textbtn" href="/events?view=calendar&scope=mine" how="navigate">
            캘린더에서 모두 보기
          </Go>
        </div>
      </div>
      <SoonEvents applied={new Set(applied.map((e) => e.eventId))} />
      <section className="section">
        <SectionHead title="내 동아리">
          <Go className="textbtn" href={clubs.length ? '/club?list=1' : '/clubs'} how={clubs.length ? 'navigate' : undefined}>
            {clubs.length ? '모두 보기' : '동아리 찾기'}
          </Go>
        </SectionHead>
        {clubs.map((c) => (
          <Go key={c.clubId} className="list-row" href={`/club?clubId=${c.clubId}`} how="navigate">
            <Avatar url={c.coverThumbUrl} name={c.name} />
            <span className="row-main">
              <b>{c.name}</b>
              {c.school || c.newPostCount ? <span>{[c.school?.name, newPostsText(c)].filter(Boolean).join(', ')}</span> : null}
            </span>
            <span className="row-side">{roleOf(c)}</span>
          </Go>
        ))}
        {clubs.length ? null : <p className="meta">가입한 동아리가 없어요</p>}
      </section>
    </>
  );
}
