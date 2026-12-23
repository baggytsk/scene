import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../api/errors';
import { monthDay, seoulDate } from '../reservation/seoul';
import { Button, Empty, ErrorState, Loading, Row, Segmented } from '../ui/kit';
import type { ManagedEvent, When } from './api';
import { manageStatus } from './codes';

const WHENS = [
  { value: 'UPCOMING', label: '다가오는' },
  { value: 'PAST', label: '지난' },
] as const;

/** 내가 연 행사 · 동아리 행사가 함께 쓰는 목록 */
export function ManagedList({
  when,
  onWhen,
  query,
  onRegister,
}: {
  when: When;
  onWhen: (when: When) => void;
  query: { data?: { items: ManagedEvent[] }; isPending: boolean; isRefetching: boolean; error: unknown; refetch: () => unknown };
  onRegister: () => void;
}) {
  return (
    <>
      <Segmented options={WHENS} value={when} onChange={onWhen} />
      {query.isPending ? (
        <Loading />
      ) : !query.data ? (
        <ErrorState message={messageOf(query.error)} onRetry={() => void query.refetch()} />
      ) : (
        <FlatList
          data={query.data.items}
          keyExtractor={(e) => e.eventId}
          renderItem={({ item }) => (
            <Row title={item.title} sub={`${monthDay(seoulDate(item.startsAt))}, ${manageStatus(item.status, item.review)}`} onPress={() => router.push(`/events/${item.eventId}/manage`)} />
          )}
          ListEmptyComponent={
            when === 'UPCOMING' ? (
              <Empty title="아직 등록한 행사가 없어요" action={<Button label="행사 등록하기" onPress={onRegister} />}>
                등록하면 검수 후 공개돼요.
              </Empty>
            ) : (
              <Empty>지난 행사가 없어요</Empty>
            )
          }
          refreshing={query.isRefetching}
          onRefresh={() => void query.refetch()}
        />
      )}
    </>
  );
}
