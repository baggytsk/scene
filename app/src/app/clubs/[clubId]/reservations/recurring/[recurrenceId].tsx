import { router, useLocalSearchParams } from 'expo-router';
import { View } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { useCancelRecurrence, useRecurrences, useResources, useUpdateRecurrence } from '../../../../../reservation/api';
import { RecurrenceForm } from '../../../../../reservation/RecurrenceForm';
import { Button, Empty, ErrorText, Loading, confirm } from '../../../../../ui/kit';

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
    if (await confirm('남은 회차를 모두 취소할까요?', '시작 전 회차가 모두 취소되고 담당자에게 알림이 가요.', '모두 취소')) {
      cancel.mutate(recurrenceId, { onSuccess: () => router.back() });
    }
  };

  return (
    <ManageScreen title="정기 예약" club={club} need="RESERVATION_APPROVE">
      <ErrorText>{list.error ? messageOf(list.error) : cancel.error ? messageOf(cancel.error) : undefined}</ErrorText>
      {list.isPending ? <Loading /> : null}
      {list.data && !current ? <Empty>볼 수 없어요. 끝났거나 취소된 정기 예약일 수 있어요</Empty> : null}
      {current ? (
        <View style={{ flex: 1, gap: 12 }}>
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
                skipDates: input.skipDates,
              });
              router.back();
            }}
          />
          <Button variant="plain" label="남은 회차 취소" busy={cancel.isPending} onPress={doCancel} />
        </View>
      ) : null}
    </ManageScreen>
  );
}
