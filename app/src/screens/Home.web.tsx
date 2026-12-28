import { router } from 'expo-router';
import { useState, type FormEvent } from 'react';
import { useMe, type Me } from '../auth/session';
import { loginThenReturn } from '../auth/returnTo';
import { useClubSearch, useMyClubs } from '../club/api';
import { newPostsText, roleOf } from '../club/members';
import { useAppliedEvents, useAppliedStatus, useEventWindow, useScrapped, type EventCard as Event } from '../event/api';
import { NO_FILTER, withTab } from '../event/filter';
import { daysOf } from '../event/when';
import { useMyReservations } from '../reservation/api';
import { useShortcut } from '../reservation/useShortcut';
import { STATUSES } from '../reservation/codes';
import { addDays, dayLabel, rangeLabel, seoulDate, timeLabel, todaySeoul } from '../reservation/seoul';
import { clock, fullDay } from '../web/format';
import { Go } from '../web/Go';
import { Page } from '../web/Page';
import { Avatar, CardsLoading, ClubCard, Empty, EventCard, EventGrid, Failed, Loading, SectionHead } from '../web/parts';

/** 매주 하는 수업이 늘 맨 위에 오지 않게 행사만 */
const EVENTS = withTab(NO_FILTER, 'event');
/** 다가오는 행사와 마감 임박을 고르는 창 (앱 홈과 같다) */
const SOON_DAYS = 42;
const SOON_CARDS = 3;
const DEADLINE_CARDS = 3;
const GUEST_DEADLINE_CARDS = 4;
/** 마감 임박으로 보는 달력 날짜 차이 */
const DEADLINE_DAYS = 7;

export default function Home() {
  const me = useMe();
  return <Page title="홈">{me.isPending ? <Loading /> : me.data ? <MemberHome me={me.data} /> : <GuestHome />}</Page>;
}

/** 게스트 첫 화면은 검색이 중심이다. 인기 장르 칩은 탐색의 장르 필터로 이어지고, 적은 검색어는 함께 넘긴다 */
const GUEST_GENRES = [
  { value: 'LOCKING', label: '락킹' },
  { value: 'POPPING', label: '팝핑' },
  { value: 'WAACKING', label: '왁킹' },
  { value: 'HIPHOP', label: '힙합' },
  { value: 'BREAKING', label: '브레이킹' },
  { value: 'ALL', label: '올장르' },
] as const;

function GuestHome() {
  const [q, setQ] = useState('');
  const clubs = useClubSearch({ q: '' });
  const first = clubs.data?.pages[0];
  const search = (event: FormEvent) => {
    event.preventDefault();
    const typed = q.trim();
    router.push(typed ? `/search?q=${encodeURIComponent(typed)}` : '/search');
  };
  const genreHref = (genre: string) => `/events?tab=event&genres=${genre}${q.trim() ? `&q=${encodeURIComponent(q.trim())}` : ''}`;
  return (
    <>
      <div className="guest-hero">
        <div>
          <h1>대학 스트릿댄스 행사와 동아리를 한곳에서</h1>
          <p>배틀, 쇼케이스, 클래스와 동아리 연습실 예약까지. 행사와 동아리는 로그인 없이 둘러봐요.</p>
          <form className="guest-search" role="search" onSubmit={search}>
            <input
              aria-label="행사와 클래스, 동아리 검색"
              type="search"
              value={q}
              maxLength={30}
              placeholder="행사, 클래스, 동아리를 찾아보세요"
              onChange={(event) => setQ(event.target.value)}
            />
            {q ? (
              <button className="textbtn" type="button" aria-label="검색어 지우기" onClick={() => setQ('')}>
                지우기
              </button>
            ) : null}
            <button className="primary" type="submit">
              찾기
            </button>
          </form>
          <p className="guest-genres">인기 장르</p>
          <div className="chips">
            {GUEST_GENRES.map((g) => (
              <Go key={g.value} className="chip" href={genreHref(g.value)} how="navigate">
                {g.label}
              </Go>
            ))}
          </div>
          <div className="guest-actions">
            <Go className="primary" href="/events" how="navigate">
              행사 둘러보기
            </Go>
            <button className="secondary" type="button" onClick={() => loginThenReturn('/home')}>
              로그인하기
            </button>
          </div>
        </div>
      </div>
      <section className="section">
        <SectionHead title="마감 임박 행사">
          <Go className="textbtn" href="/events" how="navigate">
            탐색에서 보기
          </Go>
        </SectionHead>
        <DeadlineCards limit={GUEST_DEADLINE_CARDS} />
      </section>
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

/** 오늘 이후 행사를 행사 날짜가 이른 순서로 */
function useSoonEvents() {
  const list = useEventWindow(todaySeoul(), SOON_DAYS, EVENTS);
  const now = Date.now();
  const items = (list.data?.items ?? []).filter((e) => e.status === 'PUBLISHED' && Date.parse(e.endsAt) > now);
  return { list, items };
}

/** 마감 날짜. 0시 마감은 그 전날까지다 */
const lastDay = (iso: string) => seoulDate(new Date(Date.parse(iso) - 1).toISOString());
const daysTo = (date: string) => Math.round((Date.parse(date) - Date.parse(todaySeoul())) / 86400_000);

/** 신청 마감이 오늘부터 7일 이내인 행사, 마감 시각이 이른 순서 */
function deadlineEvents(items: Event[]): Event[] {
  const now = Date.now();
  return items
    .filter((e) => e.closesAt && !e.applyClosed && Date.parse(e.closesAt) > now && daysTo(lastDay(e.closesAt)) <= DEADLINE_DAYS)
    .sort((a, b) => Date.parse(a.closesAt!) - Date.parse(b.closesAt!));
}

function deadlineLabel(e: Event): string {
  const day = lastDay(e.closesAt!);
  const left = daysTo(day);
  const time = timeLabel(e.closesAt!);
  return `${left <= 0 ? '오늘 신청 마감' : `신청 마감 D-${left}`}, ${dayLabel(day)} ${time === '00:00' ? '24:00' : time}까지`;
}

function Card({ event, applied, scrapped, eager }: { event: Event; applied?: boolean; scrapped?: boolean; eager?: boolean }) {
  // 목록 스크랩은 한 것만 표시하고 켜고 끄기는 상세에서만 (parts의 EventCard)
  return <EventCard event={event} applied={applied} scrapped={scrapped} eager={eager} />;
}

function SoonEvents({ applied, scrapped }: { applied?: Set<string>; scrapped?: Set<string> }) {
  const { list, items } = useSoonEvents();
  const soon = [...items].sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt)).slice(0, SOON_CARDS);
  return (
    <section className="home-soon" aria-label="다가오는 행사">
      <SectionHead title="다가오는 행사">
        <Go className="textbtn" href="/events" how="navigate">
          모두 보기
        </Go>
      </SectionHead>
      {list.isPending ? (
        <CardsLoading count={SOON_CARDS} />
      ) : list.isError && !list.data ? (
        <Failed title="행사를 불러오지 못했어요" error={list.error} onRetry={() => void list.refetch()} as="h3" />
      ) : soon.length ? (
        <EventGrid>
          {soon.map((e, i) => (
            <Card key={e.eventId} event={e} applied={applied?.has(e.eventId)} scrapped={scrapped?.has(e.eventId)} eager={i < 3} />
          ))}
        </EventGrid>
      ) : (
        <Empty as="h3" title="아직 다가오는 행사가 없어요" />
      )}
    </section>
  );
}

/** 마감 임박 카드 묶음 (게스트 홈) */
function DeadlineCards({ limit }: { limit: number }) {
  const { list, items } = useSoonEvents();
  const deadlines = deadlineEvents(items).slice(0, limit);
  if (list.isPending) return <CardsLoading count={limit} />;
  if (list.isError && !list.data) return <Failed title="행사를 불러오지 못했어요" error={list.error} onRetry={() => void list.refetch()} as="h3" />;
  if (!deadlines.length) return <Empty as="h3" title="마감이 임박한 행사가 없어요" />;
  return (
    <EventGrid>
      {deadlines.map((e, i) => (
        <Card key={e.eventId} event={e} eager={i < 3} />
      ))}
    </EventGrid>
  );
}

/** 마감 임박 오른쪽 레일: 처음 3건, 나머지는 더보기로 편다 */
function DeadlineRail() {
  const { list, items } = useSoonEvents();
  const [open, setOpen] = useState(false);
  const deadlines = deadlineEvents(items);
  const shown = open ? deadlines : deadlines.slice(0, DEADLINE_CARDS);
  return (
    <section className="panel home-deadlines" aria-label="마감 임박">
      <h2>마감 임박</h2>
      {list.isPending ? (
        <p className="meta">불러오고 있어요</p>
      ) : list.isError && !list.data ? (
        <Failed title="마감 임박을 불러오지 못했어요" error={list.error} onRetry={() => void list.refetch()} as="h3" />
      ) : deadlines.length ? (
        <>
          {shown.map((e) => (
            <Go key={e.eventId} className="list-row" href={`/events/${e.eventId}`}>
              <span className="row-main">
                <b>{e.title}</b>
                <span>{deadlineLabel(e)}</span>
              </span>
            </Go>
          ))}
          {deadlines.length > DEADLINE_CARDS && !open ? (
            <button className="textbtn" type="button" onClick={() => setOpen(true)}>
              {`마감 임박 ${deadlines.length - DEADLINE_CARDS}건 더보기`}
            </button>
          ) : null}
        </>
      ) : (
        <p className="meta">7일 안에 마감하는 행사가 없어요</p>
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
  const scrapped = useScrapped(signedIn);
  const todayPlans = plans.filter((p) => p.date === todaySeoul());
  const today = todayPlans[0];
  return (
    <>
      <div className="sec-head">
        <h1>홈</h1>
      </div>
      <div className="home-grid">
        <div className="home-main">
          <div className="today-card">
            <small>{`오늘, ${fullDay(todaySeoul())}`}</small>
            {today ? (
              <>
                <h2>{today.title}</h2>
                <p>
                  {`${today.when}, ${today.place}`}
                  <br />
                  {today.event ? '신청한 행사예요.' : today.state}
                  {todayPlans.length > 1 ? ` 오늘 일정이 ${todayPlans.length}개 있어요.` : null}
                </p>
                <div className="guest-actions">
                  <Go className="primary" href={today.href}>
                    {today.event ? '행사 보기' : '예약 보기'}
                  </Go>
                  <Go className="secondary" href="/events?view=calendar&scope=mine" how="navigate">
                    캘린더에서 모두 보기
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
          <SoonEvents applied={new Set(applied.map((e) => e.eventId))} scrapped={scrapped} />
        </div>
        <div className="home-rail">
          <section className="panel home-shortcuts" aria-label="바로가기">
            <h2>바로가기</h2>
            {shortcut ? (
              <Go className="list-row" href={shortcut.href}>
                <span className="row-main">
                  <b>연습실 예약</b>
                  <span>{shortcut.label}</span>
                </span>
              </Go>
            ) : (
              <Go className="list-row" href="/clubs">
                <span className="row-main">
                  <b>동아리 찾기</b>
                  <span>가입한 동아리의 연습실을 예약해요</span>
                </span>
              </Go>
            )}
            <Go className="list-row" href="/me/applications">
              <span className="row-main">
                <b>신청한 행사와 클래스</b>
              </span>
            </Go>
            <Go className="list-row" href="/me/scraps">
              <span className="row-main">
                <b>스크랩한 행사와 클래스</b>
              </span>
            </Go>
          </section>
          <section className="panel home-clubs" aria-label="내 동아리">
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
          <DeadlineRail />
        </div>
      </div>
    </>
  );
}
