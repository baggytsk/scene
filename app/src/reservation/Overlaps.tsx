import { useState } from 'react';
import { View } from 'react-native';
import { Button, ErrorState, Note, Row, Text } from '../ui/kit';
import { type } from '../ui/tokens';
import { usePendingReservations, type Reservation } from './api';
import { STATUSES, personName } from './codes';
import { rangeLabel } from './seoul';

/** '민지, 정기 연습' / 시각 · 상태 · 함께 쓰는 사람 */
function OverlapRow({ r }: { r: Reservation }) {
  const people = (r.participants ?? []).map(personName).join(', ');
  return (
    <Row
      lines={2}
      subLines={0}
      title={[r.owner && personName(r.owner), r.memo].filter(Boolean).join(', ') || '예약'}
      sub={[rangeLabel(r.startsAt, r.endsAt), [STATUSES[r.status], r.recurrenceId && '정기'].filter(Boolean).join(', '), people && `함께 쓰는 사람 ${people}`].filter(Boolean).join('\n')}
    />
  );
}

/** 막으려는 시간과 겹치는 승인 대기. 막으면 서버가 함께 거절한다 */
export function usePendingOverlaps(clubId: string, enabled: boolean, resourceId: string, startsAt: string, endsAt: string) {
  const query = usePendingReservations(clubId, enabled);
  const items = (query.data?.items ?? []).filter((r) => r.resourceId === resourceId && Date.parse(r.startsAt) < Date.parse(endsAt) && Date.parse(r.endsAt) > Date.parse(startsAt));
  return { items, error: query.isError && !query.data, refetch: () => void query.refetch() };
}

export function PendingOverlaps({ pending }: { pending: ReturnType<typeof usePendingOverlaps> }) {
  if (pending.error) return <ErrorState title="겹치는 승인 대기를 확인하지 못했어요" message="그대로 막으면 겹치는 승인 대기는 거절돼요." onRetry={pending.refetch} />;
  if (!pending.items.length) return null;
  return (
    <View style={{ gap: 6 }}>
      <Text style={type.bodyStrong}>{`함께 거절되는 승인 대기 ${pending.items.length}개`}</Text>
      {pending.items.map((r) => (
        <OverlapRow key={r.reservationId} r={r} />
      ))}
      <Note>이 신청들은 거절되고 신청자에게 알림이 가요.</Note>
    </View>
  );
}

/**
 * 막기 전에 확인할 확정 예약. 서버는 지금 겹치는 것이 확인한 목록에 모두 있어야 받는다.
 * 다시 보낼 때 전에 확인한 것과 합친다: 새 목록만 보내면 번갈아 나타날 때 끝나지 않는다
 */
export function useOverlapConfirm() {
  const [items, setItems] = useState<Reservation[]>([]);
  const [confirmed, setConfirmed] = useState<string[]>([]);
  return {
    items,
    show: setItems,
    /** 이번에 보낼 목록 */
    confirm: (ids: string[]) => {
      const all = [...new Set([...confirmed, ...ids])];
      setConfirmed(all);
      return all;
    },
    reset: () => {
      setItems([]);
      setConfirmed([]);
    },
  };
}

/** 차단 · 점검과 겹치는 확정 예약. 확인하면 취소하고 이어 간다 */
export function Overlaps({ items, what, busy, onConfirm }: { items: Reservation[]; /** '차단하기' · '점검 켜기' */ what: string; busy: boolean; onConfirm: (ids: string[]) => void }) {
  return (
    <View style={{ gap: 6 }}>
      <Text style={type.bodyStrong}>{`이 시간에 확정된 예약 ${items.length}개`}</Text>
      {items.map((r) => (
        <OverlapRow key={r.reservationId} r={r} />
      ))}
      <Note>이 예약들은 취소되고 담당자와 함께 쓰는 사람에게 알림이 가요.</Note>
      <Button label={`이 예약들을 취소하고 ${what}`} busy={busy} onPress={() => onConfirm(items.map((r) => r.reservationId))} />
    </View>
  );
}
