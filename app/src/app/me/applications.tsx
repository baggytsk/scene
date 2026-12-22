import { Redirect, router } from 'expo-router';
import { useState } from 'react';
import { ActivityIndicator, FlatList, View } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useMyApplications, type MyApplication, type When } from '../../event/api';
import { priceLabel } from '../../event/codes';
import { label } from '../../reservation/seoul';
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
        <Loading />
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
              <View>
                <Empty>아직 신청한 행사가 없어요</Empty>
                <Button variant="secondary" label="행사 둘러보기" onPress={() => router.navigate('/events')} />
              </View>
            ) : (
              <Empty>지난 행사가 없어요</Empty>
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
      sub={`${label(a.event.startsAt)} · ${a.ticketName} · ${priceLabel(a.price)}`}
      right={gone ? <Badge label={gone} tone={a.event.status === 'CANCELED' ? 'danger' : 'default'} /> : undefined}
      onPress={() => router.push(`/events/${a.event.eventId}`)}
    />
  );
}
