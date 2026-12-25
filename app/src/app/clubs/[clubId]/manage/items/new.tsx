import { router } from 'expo-router';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { ItemForm } from '../../../../../item/ItemForm';
import { useSaveItem } from '../../../../../item/api';

export default function NewItem() {
  const { clubId, club } = useManaged();
  const save = useSaveItem(clubId);
  return (
    <ManageScreen title="물품 추가" club={club} need="RESOURCE_MANAGE">
      <ItemForm
        busy={save.isPending}
        onSubmit={async (body) => {
          await save.mutateAsync({ body });
          router.back();
        }}
      />
    </ManageScreen>
  );
}
