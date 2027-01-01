import { Redirect, router } from 'expo-router';
import { useEffect, useMemo, useState } from 'react';
import { ActivityIndicator, FlatList, View } from 'react-native';
import { ApiError, messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useMarkedEvents, useMyApplications, type AppliedEvent, type MyApplication, type When } from '../../event/api';
import { EventLine } from '../../event/ExploreRow';
import type { Mark } from '../../event/display';
import { ListLoading, RetryLine } from '../../ui/blocks';
import { Button, Empty, ErrorState, Header, Loading, Note, Screen, Segmented } from '../../ui/kit';
import { ProfileShell, useWebWide } from '../../me/ProfileShell';
import { EventPanel } from '../../me/EventPanel';
import { space } from '../../ui/tokens';
import { isWeb } from '../../auth/tokens';

const WHENS = [
  { value: 'UPCOMING', label: '다가오는' },
  { value: 'PAST', label: '지난' },
] as const;

/** S-53 내가 신청한 행사 */
export default function MyApplicationsScreen() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data && me.isError)
    return (
      <ProfileShell><Screen wide={isWeb}>
        <Header title={isWeb ? '신청한 행사와 클래스' : '내가 신청한 행사'} />
        <ErrorState title="회원 정보를 불러오지 못했어요" message={messageOf(me.error)} onRetry={() => void me.refetch()} />
      </Screen></ProfileShell>
    );
  if (!me.data) return <Redirect href="/login" />;
  return <Applications />;
}

type RowItem = { key: string; event: AppliedEvent; application?: MyApplication };

function Applications() {
  const [when, setWhen] = useState<When>('UPCOMING');
  const [pickedId, setPickedId] = useState<string>();
  const wide = useWebWide();
  const mine = useMyApplications(when);
  const marked = useMarkedEvents(when);
  const { hasNextPage, isFetchingNextPage, isError: mineError, fetchNextPage } = mine;
  // 직접 표시한 행사와 날짜순으로 섞으려면 앱 신청을 끝까지 받아야 한다
  useEffect(() => {
    if (hasNextPage && !isFetchingNextPage && !mineError) void fetchNextPage();
  }, [hasNextPage, isFetchingNextPage, mineError, fetchNextPage]);
  const rows = useMemo<RowItem[]>(() => {
    const byEvent = new Map<string, RowItem>();
    for (const a of mine.data?.pages.flatMap((p) => p.items) ?? []) {
      if (!byEvent.has(a.event.eventId)) byEvent.set(a.event.eventId, { key: a.applicationId, event: a.event, application: a });
    }
    for (const e of marked.data?.items ?? []) {
      if (!byEvent.has(e.eventId)) byEvent.set(e.eventId, { key: `marked-${e.eventId}`, event: e });
    }
    const direction = when === 'UPCOMING' ? 1 : -1;
    return [...byEvent.values()].sort((a, b) => direction * (Date.parse(a.event.startsAt) - Date.parse(b.event.startsAt)));
  }, [mine.data, marked.data, when]);
  const picked = rows.find((r) => r.event.eventId === pickedId) ?? rows[0];
  const mineFailed = mine.isError && !mine.data;
  const markedFailed = marked.isError && !marked.data;
  const loading = (mine.isPending && !mine.data) || (marked.isPending && !marked.data);
  const refresh = () => Promise.all([mine.refetch(), marked.refetch()]);
  const failure = (what: string, error: unknown, onRetry: () => void) =>
    unsupported(error) ? <Note>{`서버가 아직 ${what} 지원하지 않아 보여 주지 못해요.`}</Note> : <RetryLine what={what} onRetry={onRetry} />;
  const header = (
    <View>
      {mineFailed ? failure('앱에서 신청한 행사를', mine.error, () => void mine.refetch()) : null}
      {markedFailed ? failure('직접 표시한 행사를', marked.error, () => void marked.refetch()) : null}
      {!mineFailed && mine.isError && !unsupported(mine.error) ? (
        <RetryLine what="앱에서 신청한 행사를" onRetry={() => void (mine.hasNextPage ? mine.fetchNextPage() : mine.refetch())} />
      ) : null}
      {!markedFailed && marked.isError && !unsupported(marked.error) ? <RetryLine what="직접 표시한 행사를" onRetry={() => void marked.refetch()} /> : null}
    </View>
  );
  const bothFailed = mineFailed && markedFailed;
  const emptyBlocked = !rows.length && (mineFailed || markedFailed);
  return (
    <ProfileShell><Screen wide={isWeb}>
      <Header title={isWeb ? '신청한 행사와 클래스' : '내가 신청한 행사'} />
      <Note>앱 밖에서 신청하고 '신청했어요'로 표시한 행사도 여기에 모여요.</Note>
      <View style={wide ? { maxWidth: 360 } : undefined}>
        <Segmented options={WHENS} value={when} onChange={setWhen} />
      </View>
      {wide && !loading ? <Note>{`${when === 'UPCOMING' ? '다가오는' : '지난'} 신청 ${rows.length}건`}</Note> : null}
      {loading && !rows.length ? (
        <ListLoading what="신청을" left="poster" />
      ) : bothFailed || emptyBlocked ? (
        unsupported(mine.error) && unsupported(marked.error) ? (
          <ErrorState title="아직 지원하지 않는 서버예요" message="서버가 아직 신청한 행사를 지원하지 않아요." />
        ) : mineFailed && !markedFailed && unsupported(mine.error) ? (
          <ErrorState title="아직 지원하지 않는 서버예요" message="서버가 아직 앱에서 신청한 행사를 지원하지 않아요." />
        ) : markedFailed && !mineFailed && unsupported(marked.error) ? (
          <ErrorState title="아직 지원하지 않는 서버예요" message="서버가 아직 직접 표시한 행사를 지원하지 않아요." />
        ) : (
          <ErrorState
            message={messageOf(mineFailed && !unsupported(mine.error) ? mine.error : marked.error)}
            onRetry={() => {
              if (mineFailed && !unsupported(mine.error)) void mine.refetch();
              if (markedFailed && !unsupported(marked.error)) void marked.refetch();
            }}
          />
        )
      ) : (
        <View style={wide ? { flex: 1, flexDirection: 'row', alignItems: 'flex-start', gap: space.xl } : { flex: 1 }}>
        <FlatList
          style={wide ? { flex: 1 } : undefined}
          data={rows}
          contentContainerStyle={{ flexGrow: 1 }}
          keyExtractor={(r) => r.key}
          renderItem={({ item }) =>
            item.application ? (
              <ApplicationRow application={item.application} onPress={wide ? () => setPickedId(item.event.eventId) : undefined} />
            ) : (
              <EventLine event={item.event} place mark={markOf(item.event)} onPress={wide ? () => setPickedId(item.event.eventId) : undefined} />
            )
          }
          onEndReached={() => mine.hasNextPage && !mine.isFetchingNextPage && mine.fetchNextPage()}
          ListHeaderComponent={header}
          ListEmptyComponent={
            when === 'UPCOMING' ? (
              <Empty icon="events" title="아직 신청한 행사가 없어요" action={<Button label="행사 둘러보기" onPress={() => router.navigate('/events')} />}>
                앱 밖에서 신청한 뒤 행사 상세에서 표시하면 여기에 모여요.
              </Empty>
            ) : (
              <Empty icon="events" title="지난 행사가 없어요" action={<Button label="행사 둘러보기" onPress={() => router.navigate('/events')} />}>
                지난 신청은 여기에 모여요.
              </Empty>
            )
          }
          ListFooterComponent={
            <View>
              {rows.some((r) => r.event.status === 'CANCELED') ? <Note>취소된 행사는 주최자 안내를 확인해 주세요.</Note> : null}
              {rows.some((r) => r.application?.status === 'CANCELED' && r.event.status !== 'CANCELED') ? <Note>신청을 취소한 행사도 여기에 남아 있어요.</Note> : null}
              {marked.data?.truncated ? <Note>표시한 행사가 많아 일부만 보여요.</Note> : null}
              {loading || mine.isFetchingNextPage ? <ActivityIndicator /> : null}
            </View>
          }
          refreshing={(mine.isRefetching && !mine.isFetchingNextPage) || marked.isRefetching}
          onRefresh={refresh}
        />
        {wide ? (
          <EventPanel
            event={picked?.event}
            status={picked ? (picked.application?.status === 'CANCELED' && picked.event.status !== 'CANCELED' ? '신청 취소' : markOf(picked.event).label) : undefined}
            note={picked ? '신청을 바꾸거나 취소하려면 주최에게 연락해 주세요.' : undefined}
          />
        ) : null}
        </View>
      )}
    </Screen></ProfileShell>
  );
}

/** 앞 서버에는 이 주소가 없다 */
const unsupported = (error: unknown) => error instanceof ApiError && error.problem.status === 404;

function ApplicationRow({ application: a, onPress }: { application: MyApplication; onPress?: () => void }) {
  return <EventLine event={a.event} place onPress={onPress} mark={a.status === 'CANCELED' && a.event.status !== 'CANCELED' ? { label: '신청 취소', tone: 'off' } : markOf(a.event)} />;
}

const markOf = (e: AppliedEvent): Mark => (e.status === 'CANCELED' ? { label: '행사 취소', tone: 'off' } : { label: '신청했어요', tone: 'mark' });
