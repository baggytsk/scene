import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { Pressable, RefreshControl, ScrollView, View, useWindowDimensions } from 'react-native';
import { isWeb } from '../../../../auth/tokens';
import { messageOf } from '../../../../api/errors';
import { useEndedLoans, useItems, type Loan } from '../../../../item/api';
import { LOAN_STATES, currentOf, periodOf, placesOf } from '../../../../item/codes';
import { Finished, ListLoading, MenuRow } from '../../../../ui/blocks';
import { Badge, ChipGroup, ErrorState, Header, Row, Note, Screen, Section, Text } from '../../../../ui/kit';
import { color, space, type } from '../../../../ui/tokens'; 

type Tab = 'now' | 'pending' | 'ended';
const TABS: { value: Tab; label: string }[] = [
  { value: 'now', label: '대여 중, 예정' },
  { value: 'pending', label: '승인 대기' },
  { value: 'ended', label: '끝난 대여' },
];

/** 물품 목록. 위에 내가 신청했거나 빌린 것 */
export default function Items() {
  const windowWidth = useWindowDimensions().width;
  const table = isWeb && windowWidth > 1023;
  const { clubId } = useLocalSearchParams<{ clubId: string }>(); 
  const list = useItems(clubId);
  // 앞 서버는 끝난 대여를 모른다: 실패하면 칩을 숨기고 지금 것만 보인다
  const past = useEndedLoans(clubId);
  const [picked, setTab] = useState<Tab>();
  const current = list.data?.mine ?? [];
  const loans: Record<Tab, Loan[]> = {
    now: current.filter((l) => l.state !== 'PENDING'),
    pending: current.filter((l) => l.state === 'PENDING'),
    ended: past.data?.items ?? [],
  };
  // 비어 있는 칩은 숨긴다. 고른 칩이 비면 남은 첫 칩으로
  const tabs = TABS.filter((t) => loans[t.value].length);
  const tab = tabs.find((t) => t.value === picked)?.value ?? tabs[0]?.value;

  return (
    <Screen>
      <Header title="물품 예약" />
      {list.isPending ? (
        <ListLoading what="물품을" />
      ) : !list.data ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <ScrollView
          contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}
          refreshControl={<RefreshControl refreshing={list.isRefetching || past.isRefetching} onRefresh={() => void Promise.all([list.refetch(), past.refetch()])} />}
        >
          {tab ? (
            <View>
              <Section title="내 대여" />
              <ChipGroup options={tabs} selected={[tab]} onPick={setTab} />
              {loans[tab].map((loan) => (
                <Row
                  plain
                  lines={2}
                  subLines={2}
                  key={loan.reservationId}
                  title={loan.itemName}
                  sub={periodOf(loan)}
                  right={<Badge label={LOAN_STATES[loan.state]} tone={loan.state === 'OVERDUE' ? 'urgent' : loan.state === 'RESERVED' ? 'applied' : 'default'} />}
                  onPress={() => router.push(`/clubs/${clubId}/items/loans/${loan.reservationId}`)}
                />
              ))}
              {tab === 'ended' ? <Note>끝난 대여는 90일 동안 보여요.</Note> : null}
            </View>
          ) : null}
          {list.data.items.length ? (
            <View>
              <Section title="빌릴 수 있는 물품" />
              {table ? (
                <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 40, borderBottomWidth: 1, borderBottomColor: color.lineStrong }}>
                  <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>물품</Text>
                  <Text style={[type.captionStrong, { flex: 1.4, minWidth: 0, color: color.sub }]}>보관, 대여 장소</Text>
                  <Text style={[type.captionStrong, { flex: 1.4, minWidth: 0, color: color.sub }]}>상태</Text>
                  <Text style={[type.captionStrong, { width: 64, textAlign: 'right', color: color.sub }]}>예약</Text>
                </View>
              ) : null}
              {list.data.items.map((item, i, all) =>
                table ? (
                  <Pressable key={item.itemId} accessibilityRole="button" accessibilityLabel={item.name} onPress={() => router.push(`/clubs/${clubId}/items/${item.itemId}`)} style={({ pressed }) => [{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 56, paddingVertical: space.sm, borderBottomWidth: 1, borderBottomColor: color.line }, pressed && { opacity: 0.7 }]}>
                    <Text style={[type.bodyStrong, { flex: 1, minWidth: 0 }]} numberOfLines={1}>{item.name}</Text>
                    <Text style={[type.caption, { flex: 1.4, minWidth: 0, color: color.sub }]} numberOfLines={2}>{placesOf(item)}</Text>
                    <Text style={[type.caption, { flex: 1.4, minWidth: 0, color: color.sub }]} numberOfLines={2}>{currentOf(item) ?? ''}</Text>
                    <Text style={[type.captionStrong, { width: 64, textAlign: 'right', color: color.subStrong }]}>예약하기</Text>
                  </Pressable>
                ) : (
                  <MenuRow key={item.itemId} last={i === all.length - 1} icon="item" title={item.name} sub={[placesOf(item), currentOf(item)].filter(Boolean).join('\n')} onPress={() => router.push(`/clubs/${clubId}/items/${item.itemId}`)} />
                ),
              )} 
            </View>
          ) : (
            <Finished icon="item" title="아직 물품이 없어요">운영진이 물품을 추가하면 여기서 빌릴 수 있어요.</Finished>
          )}
        </ScrollView>
      )}
    </Screen>
  );
}
