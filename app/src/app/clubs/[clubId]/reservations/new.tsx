import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { myPermissions, useClub, useInvalidateClub, type Member } from '../../../../club/api';
import { askAfterAction } from '../../../../notification/push';
import { useReserve, useResources } from '../../../../reservation/api';
import { MemberPicker } from '../../../../reservation/MemberPicker';
import { hourNow, isDate, rangeLabel, timeLabel, toIso, todaySeoul } from '../../../../reservation/seoul';
import { Finished } from '../../../../ui/blocks';
import { Badge, Button, Chip, Empty, ErrorText, Field, Header, InfoRow, Loading, Note, Row, Screen, Section, Sub, Text, Title, goBackOr } from '../../../../ui/kit';
import { useFormScroll } from '../../../../ui/keyboard';
import { color, space, type } from '../../../../ui/tokens';

/** 주소의 날짜 · 시가 틀리면 오늘(서울)의 다음 시각 */
function slotOf(date: unknown, hour: unknown): { date: string; hour: number } {
  const h = Number(hour);
  if (isDate(date) && Number.isInteger(h) && h >= 0 && h <= 23) {
    return { date, hour: h };
  }
  const next = hourNow() + 1;
  return next > 23 ? { date: todaySeoul(Date.now() + 3600_000), hour: 0 } : { date: todaySeoul(), hour: next };
}

type Result = { kind: 'taken' } | { kind: 'done'; confirmed: boolean; startsAt: string; endsAt: string };

/** S-35B 예약 신청: 시작 칸 · 길이 · 목적 · 함께 쓰는 부원 · (승인 권한자) 담당자 */
export default function NewReservation() {
  const params = useLocalSearchParams<{ clubId: string; resourceId: string; date?: string; hour?: string; hours?: string }>();
  const { clubId, resourceId } = params;
  const start = slotOf(params.date, params.hour);
  const me = useMe();
  const club = useClub(clubId);
  const resources = useResources(clubId);
  const reserve = useReserve(clubId);
  const invalidate = useInvalidateClub();
  const [hours, setHours] = useState(() => Math.min(24, Math.max(1, Math.floor(Number(params.hours)) || 1)));
  const [result, setResult] = useState<Result>();
  const scroll = useFormScroll();
  const [memo, setMemo] = useState('');
  const [people, setPeople] = useState<Member[]>([]);
  const [owner, setOwner] = useState<Member | null>(null);
  const [picking, setPicking] = useState<'people' | 'owner' | null>(null);

  if (club.isPending || resources.isPending || me.isPending) return <Loading />;
  const resource = resources.data?.items?.find((r) => r.resourceId === resourceId);
  const approver = myPermissions(club.data).has('RESERVATION_APPROVE');
  const maxHours = approver ? 24 : Math.min(resource?.maxHours ?? 24, 24);
  const auto = approver || resource?.approvalMode === 'AUTO';
  const toTable = () => goBackOr(`/clubs/${clubId}/reservations`);
  const startsAt = toIso(start.date, start.hour);
  const endsAt = toIso(start.date, start.hour + hours);
  const myId = me.data?.publicId ?? '';
  const ownerId = owner?.userId ?? myId;

  const submit = async () => {
    try {
      const made = await reserve.mutateAsync({
        resourceId,
        startsAt,
        endsAt,
        memo: memo.trim() || undefined,
        participantIds: people.map((p) => p.userId),
        ownerId: owner ? owner.userId : undefined,
      });
      setResult({ kind: 'done', confirmed: made.status === 'CONFIRMED', startsAt: made.startsAt, endsAt: made.endsAt });
      void askAfterAction();
    } catch (e) {
      // 그사이 다른 예약이 잡혔을 수 있다: 시간표를 다시 읽는다
      if (e instanceof ApiError && (e.problem.status === 409 || e.problem.status === 400)) {
        void invalidate(clubId);
      }
      if (e instanceof ApiError && e.code === 'RESERVATION_CONFLICT') {
        setResult({ kind: 'taken' });
      }
    }
  };

  if (result?.kind === 'taken') {
    return (
      <Screen footer={<Button label="시간표로 돌아가기" onPress={toTable} />}>
        <Header title="예약 신청" onBack={toTable} />
        <Empty title="이 시간은 방금 예약됐어요">다른 부원의 신청이 먼저 확정됐어요. 시간표에서 다른 시간을 골라보세요.</Empty>
      </Screen>
    );
  }
  if (result?.kind === 'done') {
    const time = rangeLabel(result.startsAt, result.endsAt);
    return (
      <Screen
        footer={
          <>
            <Button variant="plain" label="시간표로 돌아가기" onPress={toTable} />
            <Button label="내 예약 보기" onPress={() => router.replace(`/clubs/${clubId}/reservations/mine`)} />
          </>
        }
      >
        <Finished title={result.confirmed ? '예약이 확정됐어요' : '예약을 신청했어요'}>
          {`${resource?.name ?? ''}, ${time}\n${result.confirmed ? '시작하기 전에 알림으로 알려드릴게요.' : '운영진이 승인하면 알림으로 알려드릴게요.'}`}
        </Finished>
      </Screen>
    );
  }

  const nextDay = start.hour + hours > 24;
  return (
    <Screen footer={resource ? <Button label="예약 신청하기" onPress={submit} busy={reserve.isPending} /> : undefined}>
      <Header title="예약 신청" />
      {!resource ? (
        <Empty title="볼 수 없는 공간이에요">지워졌거나 볼 수 있는 권한이 없어요.</Empty>
      ) : (
        <ScrollView {...scroll.scrollProps} contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }} keyboardShouldPersistTaps="handled">
          <View style={{ gap: space.sm }}>
            <Title>{resource.name}</Title>
            <Sub>{`${rangeLabel(startsAt, endsAt)}, ${hours}시간`}</Sub>
          </View>
          {nextDay ? <Row title="날짜가 바뀌는 예약이에요" sub={`${rangeLabel(startsAt, endsAt).split(' – ')[1]}에 끝나요`} right={<Badge label="자정 넘김" />} /> : null}
          <View>
            <Section title="몇 시간 쓸까요?" right={<Text style={[type.rowSub, { color: color.sub }]}>{`${timeLabel(startsAt)} 시작`}</Text>} />
            <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ gap: space.sm }}>
              {Array.from({ length: maxHours }, (_, i) => i + 1).map((n) => (
                <Chip key={n} label={`${n}시간`} on={n === hours} onPress={() => setHours(n)} />
              ))}
            </ScrollView>
          </View>
          {!approver && resource.maxHours ? <Note>{`이 공간은 한 번에 최대 ${resource.maxHours}시간까지 쓸 수 있어요.`}</Note> : null}
          <Field label="예약 목적 (선택)" value={memo} onChangeText={setMemo} maxLength={100} placeholder="루틴 연습" onFocus={scroll.onFocus} />
          <View>
            <InfoRow label="승인 방식" value={auto ? '바로 예약' : '운영진 승인 필요'} />
            <InfoRow label="함께 쓰는 부원" value={people.length ? people.map((p) => p.nickname).join(', ') : '선택 안 함'} onPress={() => setPicking('people')} />
            {approver ? <InfoRow label="담당자" value={owner ? owner.nickname : '나'} onPress={() => setPicking('owner')} /> : null}
          </View>
          <Note>{[auto ? '신청하면 바로 확정돼요.' : '승인되면 알림으로 알려드려요. 같은 시간에 다른 신청이 먼저 승인되면 예약되지 않아요.', people.length ? '함께 쓰는 부원에게도 알림이 가요.' : undefined].filter(Boolean).join(' ')}</Note>
          <ErrorText>{reserve.error ? messageOf(reserve.error) : undefined}</ErrorText>
        </ScrollView>
      )}
      <MemberPicker
        clubId={clubId}
        visible={picking === 'people'}
        title="함께 쓰는 부원"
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

