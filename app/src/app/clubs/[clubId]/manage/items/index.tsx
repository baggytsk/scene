import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { useItems } from '../../../../../item/api';
import { currentOf } from '../../../../../item/codes';
import { ListLoading } from '../../../../../ui/blocks';
import { Empty, ErrorText, FAB_SPACE, FloatingButton, Row } from '../../../../../ui/kit';

/** 물품 관리 */
export default function ManageItems() {
  const { clubId, club } = useManaged();
  const list = useItems(clubId);

  return (
    <ManageScreen title="물품 관리" club={club} need="ITEM_MANAGE">
      <ErrorText>{list.error ? messageOf(list.error) : undefined}</ErrorText>
      <FlatList
        data={list.data?.items ?? []}
        keyExtractor={(i) => i.itemId}
        renderItem={({ item: i }) => <Row title={i.name} sub={[currentOf(i), i.approvalMode === 'AUTO' ? '바로 예약' : '승인 필요', i.storagePlace].filter(Boolean).join(', ')} onPress={() => router.push(`/clubs/${clubId}/manage/items/${i.itemId}`)} />}
        ListEmptyComponent={list.isPending ? <ListLoading what="물품을" /> : list.data ? <Empty title="아직 물품이 없어요">스피커처럼 함께 쓰는 물품을 추가하면 부원이 빌릴 수 있어요.</Empty> : undefined}
        contentContainerStyle={{ paddingBottom: FAB_SPACE }}
      />
      <FloatingButton label="물품 추가" onPress={() => router.push(`/clubs/${clubId}/manage/items/new`)} />
    </ManageScreen>
  );
}
