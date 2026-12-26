import { router, useLocalSearchParams } from 'expo-router';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { ItemForm } from '../../../../../item/ItemForm';
import { useDeleteItem, useItems, useSaveItem } from '../../../../../item/api';
import { Empty, ErrorText, InfoRow, Loading, confirm } from '../../../../../ui/kit';

/** 물품 고치기 · 지우기 */
export default function EditItem() {
  const { itemId } = useLocalSearchParams<{ itemId: string }>();
  const { clubId, club } = useManaged();
  const list = useItems(clubId);
  const save = useSaveItem(clubId);
  const remove = useDeleteItem(clubId);
  const current = list.data?.items.find((i) => i.itemId === itemId);

  const doDelete = async () => {
    if (await confirm('물품을 삭제할까요?', '시작 전 예약이 모두 취소되고 신청한 부원에게 알림이 가요.', '삭제하기', 'danger')) {
      remove.mutate(itemId, { onSuccess: () => router.back() });
    }
  };

  return (
    <ManageScreen title={current?.name ?? '물품'} club={club} need="ITEM_MANAGE">
      {list.isPending ? <Loading /> : null}
      {list.error ? <ErrorText>{messageOf(list.error)}</ErrorText> : null}
      {list.data && !current ? <Empty title="볼 수 없는 물품이에요">지워진 물품일 수 있어요.</Empty> : null}
      {current ? (
        <ItemForm
          clubId={clubId}
          key={current.itemId}
          current={current}
          busy={save.isPending}
          onSubmit={async (body) => {
            await save.mutateAsync({ itemId, body });
            router.back();
          }}
        >
          <InfoRow danger label="물품 삭제하기" onPress={() => !remove.isPending && void doDelete()} />
          <ErrorText>{remove.error ? messageOf(remove.error) : undefined}</ErrorText>
        </ItemForm>
      ) : null}
    </ManageScreen>
  );
}
