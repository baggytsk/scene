import { router } from 'expo-router';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { ItemForm } from '../../../../../item/ItemForm';
import { useSaveItem } from '../../../../../item/api';

export default function NewItem() {
  const { clubId, club } = useManaged();
  const save = useSaveItem(clubId);
  return (
    <ManageScreen form title="물품 추가하기" club={club} need="ITEM_MANAGE">
      <ItemForm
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
