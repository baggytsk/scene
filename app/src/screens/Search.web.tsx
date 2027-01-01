import { router, useLocalSearchParams } from 'expo-router';
import { Fragment, useEffect, useRef, useState, type FormEvent } from 'react';
import { useMe } from '../auth/session';
import { useClubSearch, useMyClubs } from '../club/api';
import { ALL_GENRE_CLUBS } from '../club/codes';
import { useAppliedEvents, useEventSearch, type EventCard as EventItem } from '../event/api';
import { tabOfKinds } from '../event/codes';
import { clearRecent, recentSearches, rememberSearch } from '../search/recent';
import { useDebounced } from '../ui/kit';
import { Go } from '../web/Go';
import { Icon } from '../web/Icon';
import { Page } from '../web/Page';
import { ClubCard, Empty, EventCard, Failed, ListLoading } from '../web/parts';

/** 행사가 아래로 밀리지 않게 동아리는 몇 개만 */
const MAX_CLUBS = 5;
/** 서버: 동아리 이름 30자 · 행사 50자 */
const MAX_LENGTH = 30;
/** 한 글자는 거의 모두와 맞아 찾지 않는다 (FN-39) */
const MIN_LENGTH = 2;

/** 웹 전체 검색. 행사 · 클래스 · 동아리 세 섹션을 늘 보여주고, 한쪽이 실패해도 찾은 쪽은 보인다 */
export default function Search() {
  const params = useLocalSearchParams<{ only?: string; q?: string }>();
  const onlyEvents = params.only === 'events';
  const me = useMe();
  const [text, setText] = useState(params.q ?? '');
  const [recent, setRecent] = useState<string[]>([]);
  const typed = text.trim();
  const short = [...typed].length < MIN_LENGTH;
  const settled = useDebounced(typed);
  const q = [...settled].length < MIN_LENGTH ? '' : settled;
  useEffect(() => {
    void recentSearches().then(setRecent);
  }, []);
  const written = useRef(params.q ?? '');
  useEffect(() => {
    written.current = q;
    router.setParams({ q: q || undefined });
  }, [q]);
  // 웹 헤더의 검색 칸은 주소만 바꾼다. 여기서 쓴 값이 아니면 입력 칸에 옮긴다
  useEffect(() => {
    const now = params.q ?? '';
    if (now === written.current) return;
    written.current = now;
    setText(now);
  }, [params.q]);

  const clubs = useClubSearch({ q }, !onlyEvents && q !== '');
  const events = useEventSearch(q);
  const mine = new Set(useMyClubs(!!me.data).data?.items?.filter((c) => c.status === 'ACTIVE').map((c) => c.clubId));
  const applied = new Set(useAppliedEvents(!!me.data).map((e) => e.eventId));

  const remember = () => {
    if (short) return;
    void rememberSearch(typed).then(recentSearches).then(setRecent);
  };
  const submit = (e: FormEvent) => {
    e.preventDefault();
    remember();
  };

  const clubsFailed = !onlyEvents && clubs.isError;
  const foundClubs = onlyEvents || clubsFailed ? [] : (clubs.data?.pages[0]?.items ?? []);
  const found = events.isError ? [] : (events.data?.items ?? []);
  const lessons = found.filter((e) => tabOfKinds(e.kinds) === 'class');
  const shows = found.filter((e) => tabOfKinds(e.kinds) === 'event');
  const waiting = typed !== settled || events.isPending || events.isPlaceholderData || (!onlyEvents && (clubs.isPending || clubs.isPlaceholderData));
  const any = foundClubs.length + found.length > 0;
  const allFailed = events.isError && (onlyEvents || clubsFailed);
  const retry = () => {
    if (events.isError) void events.refetch();
    if (clubsFailed) void clubs.refetch();
  };

  const eventSection = (title: string, rows: EventItem[]) => (
    <section className="search-sec" aria-label={title}>
      <div className="section-head">
        <h2>{title}</h2>
        <span className="search-count">{`${rows.length}개`}</span>
      </div>
      {rows.length ? (
        <div className="grid" onClick={remember}>
          {rows.map((e) => (
            <EventCard key={e.eventId} event={e} applied={applied.has(e.eventId)} />
          ))}
        </div>
      ) : (
        <p className="hint">{`찾은 ${title}가 없어요.`}</p>
      )}
    </section>
  );

  return (
    <Page title="검색">
      <div className="page-head">
        <h1>{onlyEvents ? '행사 검색' : '전체 검색'}</h1>
        <p>{onlyEvents ? '행사 이름, 주최, 장소나 장르, 형태, 지역으로 찾을 수 있어요.' : '행사와 동아리를 이름, 학교, 장르, 지역으로 찾을 수 있어요.'}</p>
      </div>
      <form className="big-search" role="search" onSubmit={submit}>
        <button className="head-search-submit" type="submit" aria-label="검색하기">
          <Icon name="search" size={20} />
        </button>
        <input
          type="search"
          autoFocus
          value={text}
          maxLength={MAX_LENGTH}
          autoComplete="off"
          placeholder={onlyEvents ? '행사 이름, 장르, 장소' : '행사, 동아리, 학교, 장르'}
          aria-label={onlyEvents ? '행사 검색' : '행사, 동아리 검색'}
          onChange={(e) => setText(e.target.value)}
        />
        {text ? (
          <button className="iconbtn" type="button" aria-label="검색어 지우기" onClick={() => setText('')}>
            <Icon name="close" size={18} />
          </button>
        ) : null}
      </form>
      {recent.length && !typed ? (
        <>
          <div className="recent-head">
            <span>최근 검색</span>
            <button className="textbtn" type="button" onClick={() => void clearRecent().then(() => setRecent([]))}>
              모두 지우기
            </button>
          </div>
          <div className="chips">
            {recent.map((r) => (
              <button key={r} className="chip" type="button" onClick={() => setText(r)}>
                {r}
              </button>
            ))}
          </div>
        </>
      ) : null}
      {!typed ? null : short ? (
        <p className="notice">2글자 이상 입력해 주세요</p>
      ) : allFailed && !waiting ? (
        <Failed title="검색하지 못했어요" error={events.error} onRetry={retry} />
      ) : !any && waiting ? (
        <ListLoading what="검색 결과를" />
      ) : !any && !events.isError && !clubsFailed ? (
        <Empty
          icon="search"
          title="검색 결과가 없어요"
          action={
            <button className="secondary" type="button" onClick={() => setText('')}>
              검색어 지우기
            </button>
          }
        >
          다른 검색어로 찾아보세요
        </Empty>
      ) : (
        <>
          {eventSection('행사', shows)}
          {eventSection('클래스', lessons)}
          {onlyEvents ? null : (
            <section className="search-sec" aria-label="동아리">
              <div className="section-head">
                <h2>동아리</h2>
                <span className="search-count">{`${foundClubs.length}개`}</span>
                {foundClubs.length > MAX_CLUBS ? (
                  <Go className="textbtn" href={`/clubs?q=${encodeURIComponent(q)}`} onClick={remember}>
                    더보기
                  </Go>
                ) : null}
              </div>
              {foundClubs.length ? (
                [false, true].map((all) => {
                  const rows = foundClubs.slice(0, MAX_CLUBS).filter((c) => !!c.byAllGenres === all);
                  return rows.length ? (
                    <Fragment key={String(all)}>
                      {all ? <h3 className="search-group">{ALL_GENRE_CLUBS}</h3> : null}
                      <div className="club-grid" onClick={remember}>
                        {rows.map((c) => (
                          <div key={c.clubId}>
                            <ClubCard club={c} />
                            {mine.has(c.clubId) ? <span className="badge soft">가입됨</span> : null}
                          </div>
                        ))}
                      </div>
                    </Fragment>
                  ) : null;
                })
              ) : (
                <p className="hint">찾은 동아리가 없어요.</p>
              )}
            </section>
          )}
          {found.length && events.data?.truncated ? <p className="notice">결과가 많아 일부만 보여요. 검색어를 더 자세히 적어 주세요.</p> : null}
          {!waiting && (events.isError || clubsFailed) ? (
            <Failed title={events.isError ? '행사를 찾지 못했어요' : '동아리를 찾지 못했어요'} error={events.isError ? events.error : clubs.error} onRetry={retry} />
          ) : null}
          {waiting ? <p className="hint" role="status">찾고 있어요</p> : null}
        </>
      )}
    </Page>
  );
}
