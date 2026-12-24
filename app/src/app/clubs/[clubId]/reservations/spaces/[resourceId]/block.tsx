import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf, overlapsOf } from '../../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../../club/manage';
import { useBlock, useResources, type Reservation } from '../../../../../../reservation/api';
import { DateHourPicker } from '../../../../../../reservation/DateHourPicker';
import { STATUSES, personName } from '../../../../../../reservation/codes';
import { addDays, hourNow, isDate, label, rangeLabel, toIso, todaySeoul } from '../../../../../../reservation/seoul';
import { Button, ErrorText, Field, Note, Row, SheetRow, Sub, Text, Title, notify } from '../../../../../../ui/kit';
import { space, type } from '../../../../../../ui/tokens';

/** 시작 칸: 주소 값이 틀리면 오늘(서울)의 다음 시각 */
function startOf(date: unknown, hour: unknown): { date: string; hour: number } {
  const h = Number(hour);
  if (isDate(date) && Number.isInteger(h) && h >= 0 && h <= 23) return { date, hour: h };
  const next = hourNow() + 1;
  return next > 23 ? { date: addDays(todaySeoul(), 1), hour: 0 } : { date: todaySeoul(), hour: next };
}

/**
 * 차단 시간 넣기. 겹치는 확정 예약이 있으면 서버가 409로 목록을 준다 →
 * 보여 주고, 확인하면 그 예약들을 취소하고 차단한다 (그사이 또 생기면 새 목록으로 다시)
 */
export default function Block() {
  const params = useLocalSearchParams<{ resourceId: string; date?: string; hour?: string }>();
  const { clubId, club } = useManaged();
  const resourceId = params.resourceId;
  const resources = useResources(clubId);
  const block = useBlock(clubId, resourceId);
  const first = startOf(params.date, params.hour);
  const [start, setStart] = useState(first);
  const [end, setEnd] = useState(first.hour === 23 ? { date: addDays(first.date, 1), hour: 0 } : { date: first.date, hour: first.hour + 1 });
  const [memo, setMemo] = useState('');
  const [overlaps, setOverlaps] = useState<Reservation[]>([]);
  const resource = resources.data?.items?.find((r) => r.resourceId === resourceId);

  const startsAt = toIso(start.date, start.hour);
  const endsAt = toIso(end.date, end.hour);
  const valid = Date.parse(endsAt) > Date.parse(startsAt);

  const submit = async (cancelIds: string[]) => {
    try {
      await block.mutateAsync({ startsAt, endsAt, memo: memo.trim() || undefined, cancelReservationIds: cancelIds });
      notify('차단했어요', rangeLabel(startsAt, endsAt));
      router.back();
    } catch (e) {
      setOverlaps(overlapsOf(e));
    }
  };
  // 시각을 바꾸면 받았던 겹침 목록은 맞지 않는다
  const change = (fn: () => void) => {
    fn();
    setOverlaps([]);
    block.reset();
  };

  return (
    <ManageScreen title="시간 차단" club={club} need="RESERVATION_APPROVE">
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }} keyboardShouldPersistTaps="handled">
        <View style={{ gap: space.sm }}>
          <Title>{resource?.name ?? '연습실'}</Title>
          <Sub>차단한 시간은 예약할 수 없어요.</Sub>
        </View>
        <View>
          <SheetRow label="시작" value={label(startsAt)}>
            <DateHourPicker label="시작" date={start.date} hour={start.hour} minDate={todaySeoul()} onChange={(date, hour) => change(() => setStart({ date, hour }))} />
          </SheetRow>
          <SheetRow label="끝" value={label(endsAt)} error={valid ? undefined : '끝이 시작보다 뒤여야 해요'}>
            <DateHourPicker label="끝" date={end.date} hour={end.hour} minDate={start.date} onChange={(date, hour) => change(() => setEnd({ date, hour }))} />
          </SheetRow>
        </View>
        <Field label="사유 (선택)" value={memo} onChangeText={setMemo} maxLength={100} placeholder="정기 점검, 부원에게 보여요" />
        {overlaps.length ? (
          <View style={{ gap: 6 }}>
            <Text style={type.bodyStrong}>{`이 시간에 확정된 예약 ${overlaps.length}개`}</Text>
            {overlaps.map((r) => (
              <Row
                key={r.reservationId}
                title={`${r.owner ? personName(r.owner) : ''}, ${STATUSES[r.status]}${r.recurrenceId ? ', 정기' : ''}`}
                sub={rangeLabel(r.startsAt, r.endsAt)}
              />
            ))}
            <Note>차단하면 이 예약들은 취소되고 담당자에게 알림이 가요. 겹치는 승인 대기는 거절돼요</Note>
            <Button label="이 예약들을 취소하고 차단하기" busy={block.isPending} onPress={() => submit(overlaps.map((r) => r.reservationId))} />
          </View>
        ) : (
          <>
            <ErrorText>{block.error ? messageOf(block.error) : undefined}</ErrorText>
            <Button label="차단하기" disabled={!valid} busy={block.isPending} onPress={() => submit([])} />
          </>
        )}
      </ScrollView>
    </ManageScreen>
  );
}
