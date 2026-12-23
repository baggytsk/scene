import { router, useLocalSearchParams } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { REGIONS } from '../../../club/codes';
import { useCancelEvent, useDeleteEvent, useEvent } from '../../../event/api';
import { manageStatus } from '../../../event/codes';
import { monthDay, seoulDate } from '../../../reservation/seoul';
import { Card, CardSub, Empty, ErrorState, Header, InfoRow, Loading, Screen, Sub, Text, Title, confirm, goBackOr, notify } from '../../../ui/kit';
import { color, space, type } from '../../../ui/tokens';

/** S-55 행사 관리 */
export default function ManageEvent() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const event = useEvent(eventId);
  const cancel = useCancelEvent(eventId);
  const remove = useDeleteEvent(eventId);

  if (event.isPending) return <Loading />;
  const e = event.data;
  if (!e?.manage?.manageable) {
    const broken = event.error && !(event.error instanceof ApiError && event.error.problem.status < 500);
    return (
      <Screen>
        <Header title="행사 관리" />
        {broken ? <ErrorState message={messageOf(event.error)} onRetry={() => event.refetch()} /> : <Empty>관리할 수 없는 행사예요</Empty>}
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

  const note =
    review?.status === 'REJECTED' && review.rejectReason
      ? `반려 사유: ${review.rejectReason}`
      : e.status === 'REVIEW'
        ? '승인되면 행사 탭에 보이고 알림을 보내 드려요.'
        : e.status === 'PUBLISHED' && review?.kind === 'CHANGE' && review.status === 'REVIEW'
          ? '승인될 때까지 바꾸기 전 내용이 보여요.'
          : undefined;

  const doCancel = async () => {
    if (!(await confirm('행사를 취소할까요?', "신청한 사람에게 알리고 '취소됨'으로 남아요. 되돌릴 수 없어요.", '행사 취소'))) return;
    try {
      await cancel.mutateAsync();
      notify('행사를 취소했어요');
    } catch (error) {
      notify('취소하지 못했어요', messageOf(error));
    }
  };
  const doDelete = async () => {
    if (!(await confirm('행사를 삭제할까요?', '행사와 댓글이 모두 사라지고 되돌릴 수 없어요.', '삭제'))) return;
    try {
      await remove.mutateAsync();
      goBackOr('/me/events');
    } catch (error) {
      const applicants = error instanceof ApiError && error.code === 'EVENT_HAS_APPLICANTS';
      notify('삭제하지 못했어요', applicants ? '신청한 사람이 있어 취소만 할 수 있어요.' : messageOf(error));
    }
  };

  return (
    <Screen>
      <Header title="행사 관리" />
      <ScrollView contentContainerStyle={{ gap: space.xl, paddingBottom: space.xxl }}>
        <View style={{ gap: space.xs }}>
          <Title>{e.title}</Title>
          <Sub>{[monthDay(seoulDate(form.startsAt)), `${REGIONS[form.region]} ${form.placeName}`, manageStatus(e.status, review)].join(', ')}</Sub>
        </View>
        {note ? (
          <Card>
            <CardSub>{note}</CardSub>
          </Card>
        ) : null}
        <View>
          {e.apply ? <InfoRow label="참가자 명단" value={`${applied}${seats}`} onPress={() => router.push(`/events/${eventId}/applicants`)} /> : null}
          {form.applyMethod === 'IN_APP' && e.status !== 'CANCELED' && !ended ? (
            <InfoRow label="신청 양식" value={e.apply && e.apply.state !== 'PREPARING' ? '설정됨' : '만들어 주세요'} onPress={() => router.push(`/events/${eventId}/form`)} />
          ) : null}
          {e.status !== 'CANCELED' && !ended ? <InfoRow label="행사 수정" onPress={() => router.push(`/events/${eventId}/edit`)} /> : null}
          <InfoRow label={isPublic ? '행사 보기' : '미리 보기'} onPress={() => router.push(`/events/${eventId}`)} />
        </View>
        <View>
          {e.status === 'PUBLISHED' && !ended ? <InfoRow danger label="행사 취소" onPress={() => !cancel.isPending && void doCancel()} /> : null}
          {applied > 0 && isPublic ? <Text style={[type.rowSub, { color: color.sub, paddingTop: space.md }]}>신청한 사람이 있어 삭제할 수 없어요</Text> : <InfoRow danger label="행사 삭제" onPress={() => !remove.isPending && void doDelete()} />}
        </View>
      </ScrollView>
    </Screen>
  );
}
