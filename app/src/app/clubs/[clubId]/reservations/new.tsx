import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { myPermissions, useClub, useInvalidateClub, type Member } from '../../../../club/api';
import { askAfterAction } from '../../../../notification/push';
import { useReserve, useResources } from '../../../../reservation/api';
import { MemberPicker } from '../../../../reservation/MemberPicker';
import { hourNow, isDate, rangeLabel, toIso, todaySeoul } from '../../../../reservation/seoul';
import { Button, ErrorText, Field, Header, Label, Loading, Row, Screen, StepButton, Sub, Text, notify } from '../../../../ui/kit';
import { type } from '../../../../ui/tokens';

/** 주소의 날짜 · 시가 틀리면 오늘(서울)의 다음 시각 */
function slotOf(date: unknown, hour: unknown): { date: string; hour: number } {
  const h = Number(hour);
  if (isDate(date) && Number.isInteger(h) && h >= 0 && h <= 23) {
    return { date, hour: h };
  }
  const next = hourNow() + 1;
  return next > 23 ? { date: todaySeoul(Date.now() + 3600_000), hour: 0 } : { date: todaySeoul(), hour: next };
}

/** 예약 신청: 시작 칸 · 길이 · 목적 · 함께하는 사람 · (승인 권한자) 담당자 */
export default function NewReservation() {
  const params = useLocalSearchParams<{ clubId: string; resourceId: string; date?: string; hour?: string }>();
  const { clubId, resourceId } = params;
  const start = slotOf(params.date, params.hour);
  const me = useMe();
  const club = useClub(clubId);
  const resources = useResources(clubId);
  const reserve = useReserve(clubId);
  const invalidate = useInvalidateClub();
  const [hours, setHours] = useState(1);
  const [memo, setMemo] = useState('');
  const [people, setPeople] = useState<Member[]>([]);
  const [owner, setOwner] = useState<Member | null>(null);
  const [picking, setPicking] = useState<'people' | 'owner' | null>(null);

  if (club.isPending || resources.isPending || me.isPending) return <Loading />;
  const resource = resources.data?.items?.find((r) => r.resourceId === resourceId);
  const approver = myPermissions(club.data).has('RESERVATION_APPROVE');
  const maxHours = approver ? 24 : Math.min(resource?.maxHours ?? 24, 24);
  const startsAt = toIso(start.date, start.hour);
  const endsAt = toIso(start.date, start.hour + hours);
  const myId = me.data?.publicId ?? '';
  const ownerId = owner?.userId ?? myId;

  const submit = async () => {
    try {
      const result = await reserve.mutateAsync({
        resourceId,
        startsAt,
        endsAt,
        memo: memo.trim() || undefined,
        participantIds: people.map((p) => p.userId),
        ownerId: owner ? owner.userId : undefined,
      });
      notify(result.status === 'CONFIRMED' ? '예약됐어요' : '승인을 기다려요', rangeLabel(result.startsAt, result.endsAt));
      router.back();
      void askAfterAction();
    } catch (e) {
      // 그사이 다른 예약이 잡혔을 수 있다: 시간표를 다시 읽는다
      if (e instanceof ApiError && (e.problem.status === 409 || e.problem.status === 400)) {
        void invalidate(clubId);
      }
    }
  };

  return (
    <Screen footer={resource ? <Button label="신청" onPress={submit} busy={reserve.isPending} /> : undefined}>
      <Header title="예약 신청" />
      {!resource ? (
        <ErrorText>볼 수 없는 공간이에요</ErrorText>
      ) : (
        <ScrollView contentContainerStyle={{ gap: 16, paddingBottom: 24 }} keyboardShouldPersistTaps="handled">
          <View style={{ gap: 4 }}>
            <Text style={type.section}>{resource.name}</Text>
            <Sub>{rangeLabel(startsAt, endsAt)}</Sub>
            {resource.approvalMode === 'APPROVAL' && !approver ? <Sub>승인 권한자가 승인하면 확정돼요</Sub> : null}
          </View>
          <View style={{ gap: 6 }}>
            <Label>길이</Label>
            <View style={{ flexDirection: 'row', alignItems: 'center', gap: 20 }}>
              <StepButton dir="prev" name="한 시간 줄이기" onPress={() => setHours((h) => Math.max(1, h - 1))} disabled={hours <= 1} />
              <Text style={{ ...type.bodyStrong, minWidth: 64, textAlign: 'center' }}>{`${hours}시간`}</Text>
              <StepButton dir="next" name="한 시간 늘리기" onPress={() => setHours((h) => Math.min(maxHours, h + 1))} disabled={hours >= maxHours} />
            </View>
            {!approver && resource.maxHours ? <Sub>{`이 공간은 1회 최대 ${resource.maxHours}시간이에요`}</Sub> : null}
          </View>
          <Field label="목적 (선택)" value={memo} onChangeText={setMemo} maxLength={100} placeholder="팀 연습" />
          <View>
            <Label>함께하는 사람 (선택)</Label>
            <Row
              title={people.length ? people.map((p) => p.nickname).join(', ') : '고르기'}
              sub={people.length ? `${people.length}명 · 예약 알림을 함께 받아요` : '최대 20명'}
              onPress={() => setPicking('people')}
            />
          </View>
          {approver ? (
            <View>
              <Label>담당자</Label>
              <Row title={owner ? owner.nickname : '나'} sub="다른 부원 대신 잡을 때 바꿔요" onPress={() => setPicking('owner')} />
            </View>
          ) : null}
          <ErrorText>{reserve.error ? messageOf(reserve.error) : undefined}</ErrorText>
        </ScrollView>
      )}
      <MemberPicker
        clubId={clubId}
        visible={picking === 'people'}
        title="함께하는 사람"
        multiple
        exclude={[ownerId]}
        initial={people}
        onDone={(picked) => {
          setPeople(picked);
          setPicking(null);
        }}
        onClose={() => setPicking(null)}
      />
      <MemberPicker
        clubId={clubId}
        visible={picking === 'owner'}
        title="담당자"
        multiple={false}
        exclude={[]}
        initial={[]}
        onDone={([picked]) => {
          setOwner(picked.userId === myId ? null : picked);
          setPeople((now) => now.filter((p) => p.userId !== picked.userId));
          setPicking(null);
        }}
        onClose={() => setPicking(null)}
      />
    </Screen>
  );
}

