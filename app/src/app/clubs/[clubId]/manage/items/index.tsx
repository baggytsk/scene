import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { useItems } from '../../../../../item/api';
import { currentOf } from '../../../../../item/codes';
import { Finished, ListLoading, MenuRow } from '../../../../../ui/blocks';
import { Button, ErrorState } from '../../../../../ui/kit';
import { space } from '../../../../../ui/tokens';

/** 물품 관리 */
export default function ManageItems() {
  const { clubId, club, perms } = useManaged();
  const list = useItems(clubId);
  const items = list.data?.items ?? [];
  const add = () => router.push(`/clubs/${clubId}/manage/items/new`);

  return (
    <ManageScreen
      title="물품 관리"
      club={club}
      need="ITEM_MANAGE"
      footer={items.length && perms.has('RESERVATION_APPROVE') ? <Button variant="secondary" label="반납 확인하기" onPress={() => router.push(`/clubs/${clubId}/manage/loans`)} /> : undefined}
    >
      {list.isPending ? (
        <ListLoading what="물품을" />
      ) : !list.data ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : !items.length ? (
        <Finished icon="item" title="등록된 물품이 없어요" action={<Button label="물품 추가하기" onPress={add} />}>
          물품을 추가하면 동아리 홈에 물품 예약이 보여요.
        </Finished>
      ) : (
        <FlatList
          data={items}
          keyExtractor={(i) => i.itemId}
          renderItem={({ item: i }) => <MenuRow icon="item" title={i.name} sub={[currentOf(i), i.approvalMode === 'AUTO' ? '바로 예약' : '승인 필요', i.storagePlace].filter(Boolean).join(', ')} onPress={() => router.push(`/clubs/${clubId}/manage/items/${i.itemId}`)} />}
          ListFooterComponent={<MenuRow last icon="plus" title="물품 추가하기" onPress={add} />}
          contentContainerStyle={{ paddingBottom: space.xxl }}
        />
      )}
    </ManageScreen>
  );
}
