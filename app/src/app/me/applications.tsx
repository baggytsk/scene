import { Redirect, router } from 'expo-router';
import { useState } from 'react';
import { ActivityIndicator, FlatList, View } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useMarkedEvents, useMyApplications, type EventCard, type MyApplication, type When } from '../../event/api';
import { APPLIED } from '../../event/sections';
import { cardWhen } from '../../event/when';
import { monthDay, seoulDate } from '../../reservation/seoul';
import { ListLoading } from '../../ui/blocks';
import { Badge, Button, Empty, ErrorState, Header, Loading, Note, Row, Screen, Section, Segmented } from '../../ui/kit';

const WHENS = [
  { value: 'UPCOMING', label: '다가오는' },
  { value: 'PAST', label: '지난' },
] as const;

/** S-53 내가 신청한 행사 */
export default function MyApplicationsScreen() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  return <Applications />;
}

function Applications() {
  const [when, setWhen] = useState<When>('UPCOMING');
  const mine = useMyApplications(when);
  const marked = useMarkedEvents(when);
  const refresh = () => Promise.all([mine.refetch(), marked.refetch()]);
  return (
    <Screen>
      <Header title="내가 신청한 행사" />
      <Segmented options={WHENS} value={when} onChange={setWhen} />
      {mine.isPending || marked.isPending ? (
        <ListLoading what="신청을" />
      ) : !mine.data || !marked.data ? (
        <ErrorState message={messageOf(mine.error ?? marked.error)} onRetry={refresh} />
      ) : (
        <FlatList
          data={mine.data.pages.flatMap((p) => p.items)}
          keyExtractor={(a) => a.applicationId}
          renderItem={({ item }) => <ApplicationRow application={item} />}
          onEndReached={() => mine.hasNextPage && !mine.isFetchingNextPage && mine.fetchNextPage()}
          ListEmptyComponent={
            marked.data.items.length ? undefined : when === 'UPCOMING' ? (
              <Empty title="아직 신청한 행사가 없어요" action={<Button label="행사 둘러보기" onPress={() => router.navigate('/events')} />}>
                마음에 드는 배틀이나 공연을 찾아보세요.
              </Empty>
            ) : (
              <Empty title="지난 행사가 없어요" />
            )
          }
          ListFooterComponent={
            mine.isFetchingNextPage ? (
              <ActivityIndicator />
            ) : !mine.hasNextPage && marked.data.items.length ? (
              <View>
                <Section title="직접 표시한 행사" />
                {marked.data.items.map((e) => (
                  <MarkedRow key={e.eventId} event={e} />
                ))}
                {marked.data.truncated ? <Note>표시한 행사가 많아 일부만 보여요.</Note> : null}
              </View>
            ) : undefined
          }
          refreshing={mine.isRefetching && !mine.isFetchingNextPage}
          onRefresh={refresh}
        />
      )}
    </Screen>
  );
}

function ApplicationRow({ application: a }: { application: MyApplication }) {
  const gone = a.event.status === 'CANCELED' ? '행사 취소' : a.status === 'CANCELED' ? '신청 취소' : undefined;
  return (
    <Row
      title={a.event.title}
      sub={`${monthDay(seoulDate(a.event.startsAt))}, ${a.ticketName}`}
      right={gone ? <Badge label={gone} /> : <Badge label={APPLIED.label} tone="applied" />}
      onPress={() => router.push(`/events/${a.event.eventId}`)}
    />
  );
}

/** 앱 밖에서 신청했다고 내가 표시한 행사 */
function MarkedRow({ event: e }: { event: EventCard }) {
  return (
    <Row
      title={e.title}
      sub={cardWhen(e)}
      right={e.status === 'CANCELED' ? <Badge label="행사 취소" /> : <Badge label={APPLIED.label} tone="applied" />}
      onPress={() => router.push(`/events/${e.eventId}`)}
    />
  );
}
