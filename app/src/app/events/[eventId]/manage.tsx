import { router, useLocalSearchParams } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { REGIONS } from '../../../club/codes';
import { useCancelEvent, useDeleteEvent, useEvent } from '../../../event/api';
import { manageStatus } from '../../../event/codes';
import { rangeLabel } from '../../../reservation/seoul';
import { Button, Card, CardSub, Empty, ErrorState, Header, Loading, Row, Screen, Sub, Text, Title, confirm, goBackOr, notify } from '../../../ui/kit';
import { space, type } from '../../../ui/tokens';

/** S-55 행사 관리. 신청 양식 · 명단은 4-2에서 더한다 */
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
  const applied = (e.apply?.tickets ?? []).reduce((sum, t) => sum + (t.appliedCount ?? 0), 0);
  const isPublic = e.status === 'PUBLISHED' || e.status === 'CANCELED';
  const form = e.manage.form;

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
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <View style={{ gap: space.xs }}>
          <Title>{e.title}</Title>
          <Sub>{`${rangeLabel(form.startsAt, form.endsAt)} · ${REGIONS[form.region]} ${form.placeName}`}</Sub>
          <Sub>{e.host.club?.name ?? '개인 행사'}</Sub>
        </View>
        <Card>
          <Text style={type.bodyStrong}>{manageStatus(e.status, review)}</Text>
          {review?.status === 'REJECTED' && review.rejectReason ? <CardSub>{`사유: ${review.rejectReason}`}</CardSub> : null}
          {e.status === 'REVIEW' ? <CardSub>승인되면 행사 탭에 보이고 알림을 보내 드려요.</CardSub> : null}
          {e.status === 'PUBLISHED' && review?.kind === 'CHANGE' && review.status === 'REVIEW' ? <CardSub>승인될 때까지 바꾸기 전 내용이 보여요.</CardSub> : null}
        </Card>
        <View>
          <Row title={isPublic ? '행사 보기' : '미리 보기'} onPress={() => router.push(`/events/${eventId}`)} />
          {e.status !== 'CANCELED' && !ended ? <Row title="행사 수정" onPress={() => router.push(`/events/${eventId}/edit`)} /> : null}
        </View>
        <View style={{ gap: space.sm }}>
          {e.status === 'PUBLISHED' && !ended ? <Button variant="secondary" label="행사 취소" onPress={doCancel} busy={cancel.isPending} /> : null}
          {applied > 0 && isPublic ? <Sub>신청한 사람이 있어 삭제할 수 없어요</Sub> : <Button variant="danger" label="행사 삭제" onPress={doDelete} busy={remove.isPending} />}
        </View>
      </ScrollView>
    </Screen>
  );
}
