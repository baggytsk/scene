import { Redirect, router } from 'expo-router';
import { useState } from 'react';
import { ActivityIndicator, FlatList } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useMyApplications, type MyApplication, type When } from '../../event/api';
import { monthDay, seoulDate } from '../../reservation/seoul';
import { ListLoading } from '../../ui/blocks';
import { Badge, Button, Empty, ErrorState, Header, Loading, Row, Screen, Segmented } from '../../ui/kit';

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
  return (
    <Screen>
      <Header title="내가 신청한 행사" />
      <Segmented options={WHENS} value={when} onChange={setWhen} />
      {mine.isPending ? (
        <ListLoading what="신청을" />
      ) : !mine.data ? (
        <ErrorState message={messageOf(mine.error)} onRetry={() => mine.refetch()} />
      ) : (
        <FlatList
          data={mine.data.pages.flatMap((p) => p.items)}
          keyExtractor={(a) => a.applicationId}
          renderItem={({ item }) => <ApplicationRow application={item} />}
          onEndReached={() => mine.hasNextPage && !mine.isFetchingNextPage && mine.fetchNextPage()}
          ListEmptyComponent={
            when === 'UPCOMING' ? (
              <Empty title="아직 신청한 행사가 없어요" action={<Button label="행사 둘러보기" onPress={() => router.navigate('/events')} />}>
                마음에 드는 배틀이나 공연을 찾아보세요.
              </Empty>
            ) : (
              <Empty title="지난 행사가 없어요" />
            )
          }
          ListFooterComponent={mine.isFetchingNextPage ? <ActivityIndicator /> : undefined}
          refreshing={mine.isRefetching && !mine.isFetchingNextPage}
          onRefresh={() => mine.refetch()}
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
      right={gone ? <Badge label={gone} tone={a.event.status === 'CANCELED' ? 'danger' : 'default'} /> : <Badge label="신청완료" tone="strong" />}
      onPress={() => router.push(`/events/${a.event.eventId}`)}
    />
  );
}
