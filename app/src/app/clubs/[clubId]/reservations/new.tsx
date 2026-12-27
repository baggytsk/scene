import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { myPermissions, useClub, useInvalidateClub } from '../../../../club/api';
import { askAfterAction } from '../../../../notification/push';
import { useReserve, useResources, useTimetable, type FreeSlot } from '../../../../reservation/api';
import { personName } from '../../../../reservation/codes';
import { FreeSlots } from '../../../../reservation/FreeSlots';
import { openRun } from '../../../../reservation/hours';
import { HoursPicker, longestFrom } from '../../../../reservation/HoursPicker';
import { MemberPicker, type Person } from '../../../../reservation/MemberPicker';
import { addDays, hourNow, isDate, mondayOf, rangeLabel, seoulDate, seoulHour, toIso, todaySeoul } from '../../../../reservation/seoul';
import { TimeCard } from '../../../../reservation/TimeCard';
import { Finished, MenuRow } from '../../../../ui/blocks';
import { Button, Check, ErrorState, ErrorText, Field, Header, Loading, Note, Screen, Section, Sub, SwitchRow, Text, Title, goBackOr } from '../../../../ui/kit';
import { useFormScroll } from '../../../../ui/keyboard';
import { color, radius, space, type } from '../../../../ui/tokens';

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

/** 화면을 보는 사이 운영진이 동의받기를 켰다. 서버 문구는 이 화면이 없는 이전 앱에 하는 말이다 */
const reserveError = (error: unknown) =>
  error instanceof ApiError && error.code === 'RESERVATION_NOTICE_REQUIRED' ? '규칙 동의가 필요한 공간이에요. 확인하고 동의해 주세요.' : messageOf(error);

/** S-35B 예약 신청: 시작 칸 · 길이 · 제목 · 함께 쓰는 사람 · (승인 권한자) 담당자 · (동의받는 공간) 주의사항 */
export default function NewReservation() {
  const params = useLocalSearchParams<{ clubId: string; resourceId: string; date?: string; hour?: string; hours?: string }>();
  const { clubId, resourceId } = params;
  const start = slotOf(params.date, params.hour);
  const me = useMe();
  const club = useClub(clubId);
  const resources = useResources(clubId);
  const monday = mondayOf(start.date);
  const table = useTimetable(clubId, resourceId, monday, addDays(monday, 6));
  const reserve = useReserve(clubId);
  const invalidate = useInvalidateClub();
  const [hours, setHours] = useState(() => Math.min(24, Math.max(1, Math.floor(Number(params.hours)) || 1)));
  const [result, setResult] = useState<Result>();
  const scroll = useFormScroll();
  const [memo, setMemo] = useState('');
  const [share, setShare] = useState(false);
  /** 동의한 주의사항의 해시. 글이 바뀌면 달라져서 동의가 저절로 풀린다 */
  const [agreed, setAgreed] = useState<string>();
  const [people, setPeople] = useState<Person[]>([]);
  const [owner, setOwner] = useState<Person | null>(null);
  const [picking, setPicking] = useState<'people' | 'owner' | null>(null);

  if (club.isPending || resources.isPending || me.isPending) return <Loading />;
  const resource = resources.data?.items?.find((r) => r.resourceId === resourceId);
  const perms = myPermissions(club.data);
  const approver = perms.has('RESERVATION_APPROVE');
  // 승인하는 사람에게는 묻지 않는다
  const noticeHash = approver ? undefined : resource?.noticeHash;
  const consented = !noticeHash || agreed === noticeHash;
  const maxHours = approver ? 24 : Math.min(resource?.maxHours ?? 24, (resource && openRun(resource, start.hour)) || 24);
  // 시작 칸에 이미 대기 신청이 있으면 0이다. 그때는 다음 예약을 따지지 않고 서버가 정한다
  const longest = longestFrom(table.data?.items ?? [], start.date, start.hour, maxHours) || maxHours;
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
        agreedNoticeHash: noticeHash,
        openToShare: share,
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

  // 제목과 함께 쓰는 사람은 그대로 두고 시간과 공간만 옮긴다. 주의사항은 그 공간 것에 새로 동의받는다
  const moveTo = (slot: FreeSlot) => {
    setAgreed(undefined);
    reserve.reset();
    router.setParams({ resourceId: slot.resourceId, date: seoulDate(slot.startsAt), hour: String(seoulHour(slot.startsAt)) });
    setResult(undefined);
  };

  if (result?.kind === 'taken') {
    return (
      <Screen footer={<Button label="시간표로 돌아가기" onPress={toTable} />}>
        <Header title="예약 신청" onBack={toTable} />
        <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          <View style={{ gap: space.sm, paddingTop: space.lg }}>
            <Title>이 시간은 방금 예약됐어요</Title>
            <Sub>다른 부원의 신청이 먼저 확정됐어요. 다른 시간을 골라보세요.</Sub>
          </View>
          <FreeSlots clubId={clubId} resourceId={resourceId} startsAt={startsAt} hours={hours} onPick={moveTo} />
        </ScrollView>
      </Screen>
    );
  }
  if (result?.kind === 'done') {
    const time = rangeLabel(result.startsAt, result.endsAt);
    return (
      <Screen>
        <Finished
          icon="check"
          title={result.confirmed ? '예약이 확정됐어요' : '예약 신청이 접수됐어요'}
          action={
            <>
              <Button label="내 예약 보기" onPress={() => router.replace(`/clubs/${clubId}/reservations/mine`)} />
              <Button variant="plain" label="동아리 홈으로" onPress={() => router.dismissTo(`/club?clubId=${clubId}`)} />
            </>
          }
        >
          {`${resource?.name ?? ''}, ${time}\n${result.confirmed ? '시작하기 전에 알림으로 알려드릴게요.' : '운영진이 승인하면 알림으로 알려드릴게요.'}`}
        </Finished>
      </Screen>
    );
  }

  if (!club.data) {
    return (
      <Screen>
        <Header title="예약 신청" onBack={toTable} />
        <ErrorState message={messageOf(club.error)} onRetry={() => void club.refetch()} />
      </Screen>
    );
  }
  if (!perms.has('RESERVATION_CREATE')) {
    return (
      <Screen>
        <Header title="예약 신청" onBack={toTable} />
        <Finished icon="lock" title="예약 권한이 없어 볼 수만 있어요" action={<Button label="시간표 보기" onPress={toTable} />} />
      </Screen>
    );
  }

  return (
    <Screen footer={resource ? <Button label={noticeHash ? '동의하고 예약하기' : '예약 신청하기'} onPress={submit} busy={reserve.isPending} disabled={!consented} /> : undefined}>
      <Header title="예약 신청" />
      {!resource ? (
        <Finished icon="alert" title="볼 수 없는 공간이에요">지워졌거나 볼 수 있는 권한이 없어요.</Finished>
      ) : (
        <ScrollView {...scroll.scrollProps} contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }} keyboardShouldPersistTaps="handled">
          <TimeCard name={resource.name} startsAt={startsAt} endsAt={endsAt} />
          {auto ? null : <MenuRow last icon="shield" title="운영진 승인이 필요해요" sub="운영진이 확인하면 확정돼요" />}
          <HoursPicker date={start.date} hour={start.hour} hours={hours} limit={maxHours} longest={longest} note={!approver && maxHours < 24} onChange={setHours} />
          <Field label="예약 제목 (선택)" value={memo} onChangeText={setMemo} maxLength={30} placeholder="루틴 연습" hint="시간표에 이 제목으로 보여요" onFocus={scroll.onFocus} />
          <View>
            <MenuRow icon="club" title="함께 쓰는 사람" sub={people.length ? people.map(personName).join(', ') : '선택 안 함'} onPress={() => setPicking('people')} />
            {approver ? <MenuRow icon="my" title="담당자" sub={owner ? personName(owner) : '나'} onPress={() => setPicking('owner')} /> : null}
            <SwitchRow label="함께 써도 괜찮아요" sub="시간표에 표시만 돼요. 이 시간에 다른 예약은 할 수 없어요" value={share} onChange={setShare} />
          </View>
          {noticeHash ? (
            <View>
              <Section title={`${resource.name} 규칙`} />
              <View style={{ borderRadius: radius.lg, backgroundColor: color.surface, padding: space.lg }}>
                <Text style={[type.prose, { color: color.subStrong }]}>{resource.notice}</Text>
              </View>
              <Check label="위 규칙에 동의해요" checked={consented} onToggle={() => setAgreed(consented ? undefined : noticeHash)} />
            </View>
          ) : null}
          <Note>{[auto ? '신청하면 바로 확정돼요.' : '승인되면 알림으로 알려드려요. 같은 시간에 다른 신청이 먼저 승인되면 예약되지 않아요.', people.length ? '함께 쓰는 사람에게도 알림이 가요.' : undefined].filter(Boolean).join(' ')}</Note>
          <ErrorText>{reserve.error ? reserveError(reserve.error) : undefined}</ErrorText>
        </ScrollView>
      )}
      <MemberPicker
        clubId={clubId}
        visible={picking === 'people'}
        title="함께 쓰는 사람"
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

