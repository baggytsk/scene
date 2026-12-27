import { router, useLocalSearchParams } from 'expo-router';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { useCancelRecurrence, useRecurrences, useResources, useUpdateRecurrence } from '../../../../../reservation/api';
import { RecurrenceForm } from '../../../../../reservation/RecurrenceForm';
import { MenuRow } from '../../../../../ui/blocks';
import { Empty, ErrorText, Loading, confirm } from '../../../../../ui/kit';

/** S-47 정기 예약 고치기 · 남은 회차 취소. 하나만 읽는 API가 없어 목록에서 찾는다 */
export default function EditRecurrence() {
  const { recurrenceId } = useLocalSearchParams<{ recurrenceId: string }>();
  const { clubId, club, perms } = useManaged();
  const approver = perms.has('RESERVATION_APPROVE');
  const list = useRecurrences(clubId, approver);
  const resources = useResources(approver ? clubId : undefined);
  const update = useUpdateRecurrence(clubId, recurrenceId);
  const cancel = useCancelRecurrence(clubId);
  const current = list.data?.items?.find((r) => r.recurrenceId === recurrenceId);

  const doCancel = async () => {
    if (await confirm('정기 예약을 종료할까요?', '시작 전 회차가 모두 취소되고 담당자에게 알림이 가요.', '종료하기')) {
      cancel.mutate(recurrenceId, { onSuccess: () => router.back() });
    }
  };

  return (
    <ManageScreen title="정기 예약 관리" club={club} need="RESERVATION_APPROVE">
      <ErrorText>{list.error ? messageOf(list.error) : cancel.error ? messageOf(cancel.error) : undefined}</ErrorText>
      {list.isPending ? <Loading /> : null}
      {list.data && !current ? <Empty title="볼 수 없는 정기 예약이에요">끝났거나 취소된 정기 예약일 수 있어요.</Empty> : null}
      {current ? (
          <RecurrenceForm
            key={current.recurrenceId}
            clubId={clubId}
            resources={resources.data?.items ?? []}
            current={current}
            busy={update.isPending}
            onSubmit={async (input) => {
              await update.mutateAsync({
                name: input.name,
                weekday: input.weekday,
                startHour: input.startHour,
                endHour: input.endHour,
                endsOn: input.endsOn,
                ownerId: input.ownerId ?? current.owner.userId,
                participantIds: input.participantIds,
                skipDates: input.skipDates,
              });
            }}
            onDone={() => router.back()}
          >
            <MenuRow last icon="close" title="정기 예약 종료하기" sub="종료하면 남은 회차가 모두 취소돼요. 한 회차만 취소하려면 시간표에서 그 예약을 눌러 주세요." onPress={() => !cancel.isPending && void doCancel()} />
          </RecurrenceForm>
      ) : null}
    </ManageScreen>
  );
}
