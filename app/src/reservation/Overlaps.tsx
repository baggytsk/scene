import { View } from 'react-native';
import { Button, Note, Row, Text } from '../ui/kit';
import { type } from '../ui/tokens';
import type { Reservation } from './api';
import { STATUSES, personName } from './codes';
import { rangeLabel } from './seoul';

/** 차단 · 점검과 겹치는 확정 예약. 확인하면 취소하고 이어 간다 */
export function Overlaps({ items, what, busy, onConfirm }: { items: Reservation[]; /** '차단하기' · '점검 켜기' */ what: string; busy: boolean; onConfirm: (ids: string[]) => void }) {
  return (
    <View style={{ gap: 6 }}>
      <Text style={type.bodyStrong}>{`이 시간에 확정된 예약 ${items.length}개`}</Text>
      {items.map((r) => (
        <Row key={r.reservationId} title={`${r.owner ? personName(r.owner) : ''}, ${STATUSES[r.status]}${r.recurrenceId ? ', 정기' : ''}`} sub={rangeLabel(r.startsAt, r.endsAt)} />
      ))}
      <Note>이 예약들은 취소되고 담당자와 함께 쓰는 부원에게 알림이 가요. 겹치는 승인 대기는 거절돼요.</Note>
      <Button label={`이 예약들을 취소하고 ${what}`} busy={busy} onPress={() => onConfirm(items.map((r) => r.reservationId))} />
    </View>
  );
}
