import { router, useLocalSearchParams } from 'expo-router';
import { useRef, useState, type ComponentProps } from 'react';
import { ScrollView, View } from 'react-native';
import { PhotoPager } from '../../../../PhotoPager';
import { ApiError, messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { myPermissions, useClub } from '../../../../club/api';
import {
  useApproveReservation,
  useCancelReservation,
  useChangeReservationOwner,
  useConfirmReturn,
  useDeleteBlock,
  useDeleteRejectReason,
  useRejectReservation,
  useLeaveReservation,
  useReservation,
  useResources,
} from '../../../../reservation/api';
import { MemberPicker } from '../../../../reservation/MemberPicker';
import { END_REASONS, STATUSES, maintenanceState, personName, takenBy } from '../../../../reservation/codes';
import { RejectScreen } from '../../../../reservation/RejectScreen';
import { deviceIsNotSeoul, rangeLabel } from '../../../../reservation/seoul';
import { TimeCard } from '../../../../reservation/TimeCard';
import { Finished, KeyValue, MenuRow, Pair } from '../../../../ui/blocks';
import { Button, ErrorState, ErrorText, Header, Loading, Note, Row, Screen, Section, Text, confirm } from '../../../../ui/kit';
import { color, space, type } from '../../../../ui/tokens';

/** 예약 상세. 알림을 눌러도 여기로 온다. 예약 승인 권한자는 승인 · 거절 · 담당자 바꾸기 · 차단 지우기 · 사용 후 기록 확인 */
export default function ReservationScreen() {
  const { clubId, reservationId } = useLocalSearchParams<{ clubId: string; reservationId: string }>();
  const me = useMe();
  const club = useClub(clubId);
  const detail = useReservation(clubId, reservationId);
  const cancel = useCancelReservation(clubId);
  const leave = useLeaveReservation(clubId);
  const approve = useApproveReservation(clubId);
  const reject = useRejectReservation(clubId);
  const eraseReason = useDeleteRejectReason(clubId);
  const changeOwner = useChangeReservationOwner(clubId);
  const unblock = useDeleteBlock(clubId);
  const confirmReturn = useConfirmReturn(clubId);
  const resources = useResources(clubId);
  const failedPhotos = useRef(new Set<string>());
  const [pickingOwner, setPickingOwner] = useState(false);
  const [rejecting, setRejecting] = useState(false);

  if (detail.isPending || club.isPending || me.isPending) return <Loading />;

  const gone =
    detail.error instanceof ApiError && (detail.error.problem.status === 403 || detail.error.problem.status === 404);
  if (!detail.data) {
    return (
      <Screen>
        <Header title="예약" />
        {gone ? <Finished icon="alert" title="볼 수 없는 예약이에요">동아리를 나갔거나 지워진 예약일 수 있어요.</Finished> : <ErrorState message={messageOf(detail.error)} onRetry={() => void detail.refetch()} />}
      </Screen>
    );
  }

  if (rejecting) {
    return <RejectScreen clubId={clubId} reservationId={reservationId} onClose={() => setRejecting(false)} onStale={() => void detail.refetch()} />;
  }

  const { reservation: r, resourceName, returnRecord: record, returnWritable, overlaps = [] } = detail.data;
  const block = r.kind === 'BLOCK';
  const open = (r.status === 'PENDING' || r.status === 'CONFIRMED') && Date.parse(r.startsAt) > Date.now();
  const approver = myPermissions(club.data).has('RESERVATION_APPROVE');
  const myId = me.data?.publicId;
  const joined = !!myId && (r.participants ?? []).some((p) => p.userId === myId);
  const error = cancel.error ?? leave.error ?? approve.error ?? reject.error ?? eraseReason.error ?? changeOwner.error ?? unblock.error ?? confirmReturn.error;
  const blockLive = block && r.status === 'CONFIRMED' && Date.parse(r.endsAt) > Date.now();

  /** 사진 주소는 길어야 12분 산다. 만료됐으면 예약을 다시 받아 새 주소로 연다 (같은 주소로는 한 번만) */
  const reloadPhotos = (url: string) => {
    if (failedPhotos.current.has(url)) return;
    failedPhotos.current.add(url);
    void detail.refetch();
  };
  const confirmable = approver && !!record && !record.confirmedAt;
  // 종료 10분 전 알림을 누르고 온 담당자에게 끝난 뒤에 남길 수 있다고 알린다
  const returnLater =
    r.mine && !block && r.status === 'CONFIRMED' && Date.parse(r.endsAt) > Date.now() && !!resources.data?.items?.find((s) => s.resourceId === r.resourceId)?.returnRecordEnabled;

  const doCancel = async () => {
    const extra = r.mine ? '' : ' 담당자와 함께 쓰는 사람에게 알림이 가요.';
    if (await confirm('예약을 취소할까요?', `${rangeLabel(r.startsAt, r.endsAt)}. 취소하면 다른 부원이 이 시간을 예약할 수 있어요.${extra}`, '취소하기')) {
      cancel.mutate(r.reservationId);
    }
  };
  const doReject = async () => {
    // 앞 서버는 사유를 모른다 (응답에 칸이 없다): 묻지 않고 거절만 한다
    if (r.rejectReason !== undefined) return setRejecting(true);
    if (await confirm('예약을 거절할까요?', rangeLabel(r.startsAt, r.endsAt), '거절하기')) reject.mutate({ reservationId: r.reservationId });
  };
  const doErase = async () => {
    if (await confirm('거절 사유를 지울까요?', '신청자와 운영진 모두에게 보이지 않아요. 되돌릴 수 없어요.', '지우기', 'danger')) {
      eraseReason.mutate(r.reservationId);
    }
  };
  const doUnblock = async () => {
    if (await confirm('차단을 풀까요?', rangeLabel(r.startsAt, r.endsAt), '풀기')) {
      unblock.mutate({ resourceId: r.resourceId, reservationId: r.reservationId }, { onSuccess: () => router.back() });
    }
  };
  const doLeave = async () => {
    if (await confirm('함께 쓰는 사람에서 빠질까요?', rangeLabel(r.startsAt, r.endsAt), '빠지기')) {
      leave.mutate(r.reservationId);
    }
  };

  const together = [(r.participants ?? []).map((p) => (p.userId === myId ? '나' : personName(p))).join(', '), r.openToShare && '함께 써도 괜찮아요'].filter(Boolean).join('\n');
  const decide = approver && open && r.status === 'PENDING' && !block;
  // 거절되거나 취소된 내 예약. 지운 공간이면 시간표가 없다
  const again = !block && r.mine && !!r.endReason && !!resources.data?.items?.some((s) => s.resourceId === r.resourceId);
  const cancelable = !block && open && (r.mine || approver);
  const state = r.maintenance ? (blockLive ? maintenanceState(r) : '점검 끝남') : block ? '차단' : r.status === 'CONFIRMED' ? '예약 확정' : STATUSES[r.status];
  const actions: ComponentProps<typeof MenuRow>[] = [];
  if (approver && open && !block) actions.push({ icon: 'club', title: '담당자 바꾸기', onPress: () => !changeOwner.isPending && setPickingOwner(true) });
  if (approver && r.recurrenceId) actions.push({ icon: 'events', title: '정기 예약 전체 보기', onPress: () => router.push(`/clubs/${clubId}/reservations/recurring/${r.recurrenceId}`) });
  if (approver && r.rejectReason) actions.push({ icon: 'trash', title: '거절 사유 지우기', onPress: () => !eraseReason.isPending && void doErase() });
  if (approver && blockLive && r.maintenance) actions.push({ icon: 'filter', title: '점검 관리', onPress: () => router.push(`/clubs/${clubId}/reservations/spaces/${r.resourceId}/closures`) });
  if (approver && blockLive && !r.maintenance) actions.push({ icon: 'lock', title: '차단 풀기', onPress: () => !unblock.isPending && void doUnblock() });
  if (!block && open && joined) actions.push({ icon: 'minus', title: '함께 쓰는 사람에서 빠지기', onPress: () => !leave.isPending && void doLeave() });
  if (cancelable && (!decide || r.mine)) actions.push({ icon: 'trash', title: '예약 취소하기', onPress: () => !cancel.isPending && void doCancel() });
  return (
    <Screen
      narrow
      footer={
        decide ? (
          <Pair
            left={<Button variant="secondary" label="거절하기" onPress={doReject} busy={reject.isPending} />}
            right={<Button label="승인하기" onPress={() => approve.mutate(r.reservationId)} busy={approve.isPending} />}
          />
        ) : confirmable || returnWritable ? (
          <>
            {returnWritable ? (
              <Button
                variant={record ? 'plain' : 'primary'}
                label={record ? '기록 고치기' : '사용 후 기록 남기기'}
                onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}/return`)}
              />
            ) : null}
            {confirmable ? <Button label="기록 확인하기" onPress={() => confirmReturn.mutate(r.reservationId)} busy={confirmReturn.isPending} /> : null}
          </>
        ) : again ? (
          <Button variant="secondary" label="시간표에서 다시 신청하기" onPress={() => router.push(`/clubs/${clubId}/reservations/spaces/${r.resourceId}`)} />
        ) : undefined
      }
    >
      <Header title={r.maintenance ? '점검' : block ? '차단된 시간' : decide ? '예약 신청 상세' : '예약 상세'} />
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <TimeCard name={resourceName} startsAt={r.startsAt} endsAt={r.endsAt} badge={state} done={!block && r.status === 'CONFIRMED'} />
        {deviceIsNotSeoul() ? <Note>시각은 모두 서울 기준이에요</Note> : null}
        <View>
          {r.memo ? <KeyValue label={block ? '사유' : '제목'} value={r.memo} /> : null}
          {!block ? <KeyValue label={decide ? '신청자' : '담당자'} value={r.mine ? '나' : r.owner ? personName(r.owner) : ''} /> : null}
          {together ? <KeyValue label="함께 쓰는 사람" value={together} /> : null}
          {r.recurrenceId ? <KeyValue label="반복" value="정기 예약 회차" /> : null}
          {r.endReason ? <KeyValue label="이유" value={END_REASONS[r.endReason]} /> : null}
          {r.rejectReason ? <KeyValue label="거절 사유" value={r.rejectReason} /> : null}
        </View>
        {decide ? <Note>승인하면 신청자에게 알림이 가요.{detail.data.overlaps ? '' : ' 같은 시간의 다른 대기는 거절돼요.'}</Note> : null}
        {decide && overlaps.length ? (
          <View>
            <Section title={`같은 시간의 다른 신청 ${overlaps.length}건`} />
            {overlaps.map((o) => (
              <Row key={o.reservationId} title={takenBy(o)} sub={rangeLabel(o.startsAt, o.endsAt)} onPress={() => router.push(`/clubs/${clubId}/reservations/${o.reservationId}`)} />
            ))}
            <Note>승인하면 이 신청들은 거절돼요.</Note>
          </View>
        ) : null}
        {r.recurrenceId && open ? <Note>취소하면 이 회차만 취소돼요</Note> : null}
        {returnLater ? <Note>예약이 끝나면 24시간 안에 여기서 사용 후 기록을 남길 수 있어요.</Note> : null}
        {returnWritable && !record ? <Note>사용 후 기록은 끝난 뒤 24시간 안에 남길 수 있어요. 남기지 않아도 괜찮아요.</Note> : null}
        {record ? (
          <View style={{ gap: space.md }}>
            <Section title="사용 후 기록" />
            {record.message ? (
              <Text selectable style={[type.prose, { color: color.sub }]}>
                {record.message}
              </Text>
            ) : null}
            <PhotoPager photos={record.photos} label="사용 후 사진" onError={reloadPhotos} />
            <Note>{`${record.confirmedAt ? '운영진이 확인했어요' : '아직 확인 전이에요'}. 담당자와 예약을 승인하는 운영진만 볼 수 있어요.`}</Note>
          </View>
        ) : null}
        <ErrorText>{error ? messageOf(error) : undefined}</ErrorText>
        <View>
          {actions.map((a, i) => (
            <MenuRow key={a.title} last={i === actions.length - 1} {...a} />
          ))}
        </View>
      </ScrollView>
      <MemberPicker
        clubId={clubId}
        visible={pickingOwner}
        title="새 담당자"
        multiple={false}
        exclude={r.owner ? [r.owner.userId] : []}
        initial={[]}
        onDone={([picked]) => {
          setPickingOwner(false);
          changeOwner.mutate({ reservationId: r.reservationId, userId: picked.userId });
        }}
        onClose={() => setPickingOwner(false)}
      />
    </Screen>
  );
}
