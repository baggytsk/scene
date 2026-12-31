import { router } from 'expo-router';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { useSaveResource } from '../../../../../reservation/api';
import { ResourceForm } from '../../../../../reservation/ResourceForm';

export default function NewSpace() {
  const { clubId, club } = useManaged();
  const save = useSaveResource(clubId);
  return (
    <ManageScreen form title="공간 추가" club={club} need="RESOURCE_MANAGE">
      <ResourceForm
        clubId={clubId}
        busy={save.isPending}
        onSubmit={async (body) => {
          await save.mutateAsync({ body });
          router.back();
        }}
      />
    </ManageScreen>
  );
}
