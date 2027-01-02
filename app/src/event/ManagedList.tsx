import { router } from 'expo-router';
import type { ReactElement } from 'react';
import { FlatList } from 'react-native';
import { messageOf } from '../api/errors';
import { monthDay, seoulDate } from '../reservation/seoul';
import { ListLoading } from '../ui/blocks';
import { Badge, Button, Empty, ErrorState, FAB_SPACE, FloatingButton, Row, Segmented } from '../ui/kit';
import type { ManagedEvent, When } from './api';
import { manageBadge } from './codes';
import { Pull } from '../ui/Pull';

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
  more,
}: {
  when: When;
  onWhen: (when: When) => void;
  query: { data?: { items: ManagedEvent[] }; isPending: boolean; isRefetching: boolean; error: unknown; refetch: () => unknown };
  /** 없으면 등록 버튼을 그리지 않는다 (만들기를 꺼 둔 때) */
  onRegister?: () => void;
  /** 목록 뒤에 이어지는 것 (동아리 명의 묶음) */
  more?: ReactElement;
}) {
  return (
    <>
      <Segmented options={WHENS} value={when} onChange={onWhen} />
      {query.isPending ? (
        <ListLoading what="행사를" />
      ) : !query.data ? (
        <ErrorState message={messageOf(query.error)} onRetry={() => void query.refetch()} />
      ) : (
        <FlatList
          data={query.data.items}
          keyExtractor={(e) => e.eventId}
          renderItem={({ item }) => <ManagedRow event={item} />}
          contentContainerStyle={{ paddingBottom: FAB_SPACE }}
          ListEmptyComponent={
            more ? undefined : when === 'UPCOMING' ? (
              onRegister ? (
                <Empty title="아직 연 행사가 없어요" action={<Button label="행사 등록하기" onPress={onRegister} />}>
                  배틀, 공연, 잼을 등록하면 검수 후 공개돼요.
                </Empty>
              ) : (
                <Empty title="다가오는 행사가 없어요" />
              )
            ) : (
              <Empty title="지난 행사가 없어요" />
            )
          }
          ListFooterComponent={more}
          refreshControl={<Pull onRefresh={() => query.refetch()} />}
        />
      )}
      {onRegister && (query.data?.items.length || more) ? <FloatingButton label="행사 등록" onPress={onRegister} /> : null}
    </>
  );
}

/** 주최 쪽 행사 한 줄. host는 동아리 명의일 때 이름 */
export function ManagedRow({ event: e, host }: { event: ManagedEvent; host?: string }) {
  const badge = manageBadge(e.status);
  const change = e.status === 'PUBLISHED' && e.review?.kind === 'CHANGE' ? (e.review.status === 'REVIEW' ? '수정 내용 검수 중' : e.review.status === 'REJECTED' ? '수정 내용 반려' : undefined) : undefined;
  return (
    <Row
      title={e.title}
      sub={e.status === 'REJECTED' ? '반려 사유 확인 후 수정해 주세요' : [host, monthDay(seoulDate(e.startsAt)), change].filter(Boolean).join(', ')}
      right={badge ? <Badge label={badge} /> : undefined}
      onPress={() => router.push(`/events/${e.eventId}/manage`)}
    />
  );
}
