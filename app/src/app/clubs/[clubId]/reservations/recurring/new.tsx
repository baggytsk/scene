import { router } from 'expo-router';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { useCreateRecurrence, useResources } from '../../../../../reservation/api';
import { RecurrenceForm } from '../../../../../reservation/RecurrenceForm';
import { Empty, ErrorText, Loading, notify } from '../../../../../ui/kit';

/** S-47 정기 예약 만들기 */
export default function NewRecurrence() {
  const { clubId, club } = useManaged();
  const resources = useResources(clubId);
  const create = useCreateRecurrence(clubId);
  const spaces = resources.data?.items ?? [];

  return (
    <ManageScreen title="정기 예약" club={club} need="RESERVATION_APPROVE">
      <ErrorText>{resources.error ? messageOf(resources.error) : undefined}</ErrorText>
      {resources.isPending ? <Loading /> : null}
      {resources.data && spaces.length === 0 ? <Empty title="먼저 공간을 만들어 주세요" /> : null}
      {spaces.length ? (
        <RecurrenceForm
          clubId={clubId}
          resources={spaces}
          busy={create.isPending}
          onSubmit={async (input) => {
            const { ownerId, skipDates, ...rest } = input;
            await create.mutateAsync({ ...rest, ownerId, skipDates });
          }}
          onDone={() => {
            notify('정기 예약을 만들었어요');
            router.back();
          }}
        />
      ) : null}
    </ManageScreen>
  );
}
