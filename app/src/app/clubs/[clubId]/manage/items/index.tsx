import { router } from 'expo-router';
import { Pressable, View, useWindowDimensions } from 'react-native';
import { isWeb } from '../../../../../auth/tokens';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { useItems, useReorderItems } from '../../../../../item/api';
import { currentOf } from '../../../../../item/codes';
import { Finished, ListLoading, MenuRow } from '../../../../../ui/blocks';
import { Button, ErrorState, ErrorText, Text } from '../../../../../ui/kit';
import { DragList, DragScroll, HANDLE_WIDTH } from '../../../../../ui/DragList';
import { color, space, type } from '../../../../../ui/tokens';

/** 물품 관리 */
export default function ManageItems() {
  const { clubId, club, perms } = useManaged();
  const list = useItems(clubId);
  const items = list.data?.items ?? [];
  const reorder = useReorderItems(clubId);
  /** 그사이 목록이 바뀌어 저장하지 못했으면 다시 읽는다 */
  const saveOrder = (next: { itemId: string }[]) =>
    reorder.mutateAsync(next.map((i) => i.itemId)).catch((e: unknown) => {
      void list.refetch();
      throw e;
    });
  const add = () => router.push(`/clubs/${clubId}/manage/items/new`);
  const canMove = list.data?.reorderable === true && items.length > 1;
  const table = isWeb && useWindowDimensions().width > 1023;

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
        <DragScroll showsVerticalScrollIndicator={false} contentContainerStyle={{ paddingBottom: space.xxl }}>
          {table ? (
              <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 40, paddingRight: canMove ? HANDLE_WIDTH : 0, borderBottomWidth: 1, borderBottomColor: color.lineStrong }}>
                <Text style={[type.captionStrong, { flex: 1.2, minWidth: 0, color: color.sub }]}>물품</Text>
                <Text style={[type.captionStrong, { flex: 1.4, minWidth: 0, color: color.sub }]}>상태</Text>
                <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>보관 장소</Text>
                <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>대여 장소</Text>
                <Text style={[type.captionStrong, { width: 84, color: color.sub }]}>예약 방식</Text>
                <Text style={[type.captionStrong, { width: 72, textAlign: 'right', color: color.sub }]}>관리</Text>
              </View>
          ) : null}
          <DragList
            items={items}
            keyOf={(i) => i.itemId}
            nameOf={(i) => i.name}
            off={!canMove}
            onReorder={saveOrder}
            render={(i) =>
            table ? (
              <Pressable accessibilityRole="button" accessibilityLabel={i.name} onPress={() => router.push(`/clubs/${clubId}/manage/items/${i.itemId}`)} style={({ pressed }) => [{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 56, paddingVertical: space.sm, }, pressed && { opacity: 0.7 }]}>
                <Text style={[type.bodyStrong, { flex: 1.2, minWidth: 0 }]} numberOfLines={1}>{i.name}</Text>
                <Text style={[type.caption, { flex: 1.4, minWidth: 0, color: color.sub }]} numberOfLines={2}>{currentOf(i) ?? ''}</Text>
                <Text style={[type.caption, { flex: 1, minWidth: 0, color: color.sub }]} numberOfLines={1}>{i.storagePlace ?? ''}</Text>
                <Text style={[type.caption, { flex: 1, minWidth: 0, color: color.sub }]} numberOfLines={1}>{i.pickupPlace ?? ''}</Text>
                <Text style={[type.caption, { width: 84, color: color.sub }]}>{i.approvalMode === 'AUTO' ? '바로 예약' : '승인 필요'}</Text>
                <Text style={[type.captionStrong, { width: 72, textAlign: 'right', color: color.subStrong }]}>상세 관리</Text>
              </Pressable>
            ) : (
              <MenuRow last right={canMove ? null : undefined} icon="item" title={i.name} sub={[currentOf(i), i.approvalMode === 'AUTO' ? '바로 예약' : '승인 필요', i.storagePlace].filter(Boolean).join(', ')} onPress={() => router.push(`/clubs/${clubId}/manage/items/${i.itemId}`)} />
            )
            }
          />
          <ErrorText>{reorder.error ? messageOf(reorder.error) : undefined}</ErrorText>
          <MenuRow last icon="plus" title="물품 추가하기" onPress={add} />
        </DragScroll>
      )}
    </ManageScreen>
  );
}
