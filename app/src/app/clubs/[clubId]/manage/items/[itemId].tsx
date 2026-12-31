import { router, useLocalSearchParams } from 'expo-router';
import { View } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { ItemForm } from '../../../../../item/ItemForm';
import { personName } from '../../../../../reservation/codes';
import { monthDay } from '../../../../../reservation/seoul';
import { useDeleteItem, useItems, useSaveItem } from '../../../../../item/api';
import { InfoBox, MenuRow } from '../../../../../ui/blocks';
import { Empty, ErrorText, Loading, Section, confirm } from '../../../../../ui/kit';
import { space } from '../../../../../ui/tokens';

/** 물품 고치기 · 지우기 */
export default function EditItem() {
  const { itemId } = useLocalSearchParams<{ itemId: string }>();
  const { clubId, club } = useManaged();
  const list = useItems(clubId);
  const save = useSaveItem(clubId);
  const remove = useDeleteItem(clubId);
  const current = list.data?.items.find((i) => i.itemId === itemId);

  const out = current?.current;

  const doDelete = async () => {
    if (await confirm('물품을 삭제할까요?', '시작 전 예약이 모두 취소되고 신청한 부원에게 알림이 가요.', '삭제하기', 'danger')) {
      remove.mutate(itemId, { onSuccess: () => router.back() });
    }
  };

  return (
    <ManageScreen form title={current?.name ?? '물품'} club={club} need="ITEM_MANAGE">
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
          {out ? (
            <View style={{ gap: space.sm }}>
              <Section title="대여 중" />
              <InfoBox items={[{ label: personName(out.borrower), value: out.overdue ? `${monthDay(out.returnsOn)} 반납 예정이었어요` : `${monthDay(out.returnsOn)} 반납 예정` }]} />
            </View>
          ) : null}
          {out ? <MenuRow last icon="trash" title="물품 삭제하기" sub="대여 중에는 삭제할 수 없어요. 반납이 끝나면 삭제할 수 있어요." /> : <MenuRow last danger icon="trash" title="물품 삭제하기" onPress={() => !remove.isPending && void doDelete()} />}
          <ErrorText>{remove.error ? messageOf(remove.error) : undefined}</ErrorText>
        </ItemForm>
      ) : null}
    </ManageScreen>
  );
}
