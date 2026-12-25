import { router, useLocalSearchParams } from 'expo-router';
import { RefreshControl, ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useItems } from '../../../../item/api';
import { LOAN_STATES, currentOf, periodOf } from '../../../../item/codes';
import { ListLoading } from '../../../../ui/blocks';
import { Badge, Empty, ErrorState, Header, Row, Screen, Section } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

/** 물품 목록. 위에 내가 신청했거나 빌린 것 */
export default function Items() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const list = useItems(clubId);

  return (
    <Screen>
      <Header title="물품" />
      {list.isPending ? (
        <ListLoading what="물품을" />
      ) : !list.data ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <ScrollView
          contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}
          refreshControl={<RefreshControl refreshing={list.isRefetching} onRefresh={() => void list.refetch()} />}
        >
          {list.data.mine.length ? (
            <View>
              <Section title="내 대여" />
              {list.data.mine.map((loan) => (
                <Row
                  key={loan.reservationId}
                  title={loan.itemName}
                  sub={periodOf(loan)}
                  right={<Badge label={LOAN_STATES[loan.state]} />}
                  onPress={() => router.push(`/clubs/${clubId}/items/loans/${loan.reservationId}`)}
                />
              ))}
            </View>
          ) : null}
          {list.data.items.length ? (
            <View>
              {list.data.mine.length ? <Section title="모든 물품" /> : null}
              {list.data.items.map((item) => (
                <Row key={item.itemId} title={item.name} sub={currentOf(item)} onPress={() => router.push(`/clubs/${clubId}/items/${item.itemId}`)} />
              ))}
            </View>
          ) : (
            <Empty title="아직 물품이 없어요">운영진이 물품을 추가하면 여기서 빌릴 수 있어요.</Empty>
          )}
        </ScrollView>
      )}
    </Screen>
  );
}
