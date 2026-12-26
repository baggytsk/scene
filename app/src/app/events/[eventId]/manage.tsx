import { router, useLocalSearchParams } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { REGIONS } from '../../../club/codes';
import { useCancelEvent, useDeleteEvent, useEvent } from '../../../event/api';
import { useEventCreation } from '../../../event/creation';
import { manageStatus } from '../../../event/codes';
import { monthDay, seoulDate } from '../../../reservation/seoul';
import { Button, Empty, ErrorState, Header, InfoRow, Loading, Note, Screen, Section, Sub, Title, confirm, goBackOr, notify } from '../../../ui/kit';
import { space } from '../../../ui/tokens';

/** S-55 행사 관리 */
export default function ManageEvent() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const event = useEvent(eventId);
  const cancel = useCancelEvent(eventId);
  const remove = useDeleteEvent(eventId);
  const creation = useEventCreation();

  if (event.isPending) return <Loading />;
  const e = event.data;
  if (!e?.manage?.manageable) {
    const broken = event.error && !(event.error instanceof ApiError && event.error.problem.status < 500);
    return (
      <Screen>
        <Header title="행사 관리" />
        {broken ? <ErrorState message={messageOf(event.error)} onRetry={() => event.refetch()} /> : <Empty title="관리할 수 없는 행사예요" />}
      </Screen>
    );
  }

  const { review } = e.manage;
  const ended = Date.parse(e.endsAt) <= Date.now();
  const tickets = e.apply?.tickets ?? [];
  const applied = tickets.reduce((sum, t) => sum + (t.appliedCount ?? 0), 0);
  const isPublic = e.status === 'PUBLISHED' || e.status === 'CANCELED';
  const form = e.manage.form;
  // 정원이 없는 종류가 섞이면 합계 정원은 뜻이 없다
  const seats = tickets.length && tickets.every((t) => t.capacity) ? ` / ${tickets.reduce((sum, t) => sum + (t.capacity ?? 0), 0)}` : '명';

  const rejected = review?.status === 'REJECTED' ? review.rejectReason : undefined;
  // 만들기를 꺼 두면 아직 공개되지 않은 행사는 지우기만 된다
  const stopped = creation.off && !e.source && (e.status === 'REVIEW' || e.status === 'REJECTED');
  const note = stopped
    ? '지금은 새 행사를 공개하지 않아요. 고치거나 다시 신청할 수도 없어요.'
    : e.status === 'REVIEW'
      ? '승인되면 탐색 탭에 보이고 알림을 보내 드려요.'
      : e.status === 'PUBLISHED' && review?.kind === 'CHANGE' && review.status === 'REVIEW'
        ? '승인될 때까지 바꾸기 전 내용이 보여요.'
        : undefined;
  const editable = e.status !== 'CANCELED' && !ended && !stopped;
  const edit = () => router.push(`/events/${eventId}/edit`);

  const doCancel = async () => {
    if (!(await confirm('행사를 취소할까요?', "신청한 사람에게 알리고 '취소됨'으로 남아요. 되돌릴 수 없어요.", '취소하기'))) return;
    try {
      await cancel.mutateAsync();
      notify('행사를 취소했어요');
    } catch (error) {
      notify('취소하지 못했어요', messageOf(error));
    }
  };
  const doDelete = async () => {
    if (!(await confirm('행사를 삭제할까요?', e.source ? '행사와 포스터 파일을 바로 내리고, 다음 일괄 등록에서도 기본으로 빠져요.' : '행사와 댓글이 모두 사라지고 되돌릴 수 없어요.', '삭제하기', 'danger'))) return;
    try {
      await remove.mutateAsync();
      goBackOr('/me/events');
    } catch (error) {
      if (error instanceof ApiError && error.code === 'PHOTO_FILES_REMAIN') {
        notify('행사는 내렸어요', error.message);
        goBackOr('/events');
        return;
      }
      const applicants = error instanceof ApiError && error.code === 'EVENT_HAS_APPLICANTS';
      notify('삭제하지 못했어요', applicants ? '신청한 사람이 있어 취소만 할 수 있어요.' : messageOf(error));
    }
  };

  return (
    <Screen footer={e.status === 'REJECTED' && editable ? <Button label="수정해서 재신청하기" onPress={edit} /> : undefined}>
      <Header title="행사 관리" />
      <ScrollView contentContainerStyle={{ gap: space.md, paddingBottom: space.xxl }}>
        <View style={{ gap: space.sm }}>
          <Title>{e.title}</Title>
          <Sub>{[monthDay(seoulDate(form.startsAt)), `${REGIONS[form.region]} ${form.placeName}`, ended ? '지난 행사' : manageStatus(e.status, review)].join(', ')}</Sub>
          {note ? <Note>{note}</Note> : null}
        </View>
        {rejected ? (
          <View>
            <Section title="반려 사유" />
            <Note>{rejected}</Note>
            {stopped ? null : <Note>고친 뒤 다시 신청하면 검수를 다시 받아요.</Note>}
          </View>
        ) : null}
        {e.apply || (form.applyMethod === 'IN_APP' && editable) ? (
          <View>
            <Section title="운영" />
            {e.apply ? <InfoRow label="참가자 명단" value={`${applied}${seats}`} onPress={() => router.push(`/events/${eventId}/applicants`)} /> : null}
            {form.applyMethod === 'IN_APP' && editable ? (
              <InfoRow label="신청 양식" value={e.apply && e.apply.state !== 'PREPARING' ? '설정됨' : '만들어 주세요'} onPress={() => router.push(`/events/${eventId}/form`)} />
            ) : null}
          </View>
        ) : null}
        <View>
          <Section title="행사" />
          {editable ? <InfoRow label="행사 수정" onPress={edit} /> : null}
          <InfoRow label={isPublic ? '행사 보기' : '미리 보기'} onPress={() => router.push(`/events/${eventId}`)} />
        </View>
        <View style={{ paddingTop: space.lg }}>
          {e.status === 'PUBLISHED' && !ended ? <InfoRow label="행사 취소" onPress={() => !cancel.isPending && void doCancel()} /> : null}
          {applied > 0 && isPublic ? <Note>신청한 사람이 있어 삭제할 수 없어요</Note> : <InfoRow danger label="행사 삭제" onPress={() => !remove.isPending && void doDelete()} />}
        </View>
      </ScrollView>
    </Screen>
  );
}
