import { router } from 'expo-router';
import { Pressable } from 'react-native';
import { PlanCard } from '../home/PlanCard';
import { Badge, Text } from '../ui/kit';
import { color, radius, size, type } from '../ui/tokens';
import type { Upcoming } from './api';
import { STATUSES } from './codes';
import { todayLabel } from './seoul';

/** 동아리 홈의 오늘 카드: 오늘 내 예약 하나. 없으면 예약하러 가기 (onReserve가 있을 때만 버튼) */
export function TodayCard({ next, loading, onReserve }: { next?: Upcoming; loading?: boolean; onReserve?: () => void }) {
  if (loading) return <PlanCard title="오늘 일정을 불러오고 있어요" />;
  if (!next) {
    return (
      <PlanCard
        title="오늘 일정이 없어요"
        action={
          onReserve ? (
            <Pressable accessibilityRole="button" onPress={onReserve} style={({ pressed }) => [{ minHeight: size.touch, justifyContent: 'center', borderRadius: radius.pill, backgroundColor: color.primary, paddingHorizontal: 18 }, pressed && { opacity: 0.7 }]}>
              <Text style={[type.captionStrong, { color: color.onPrimary }]}>예약하기</Text>
            </Pressable>
          ) : undefined
        }
      />
    );
  }
  const { reservation: r, club, resourceName } = next;
  const pending = r.status === 'PENDING';
  return (
    <PlanCard
      title={r.memo || '연습실 예약'}
      badge={pending ? <Badge small label={STATUSES.PENDING} tone="soft" /> : undefined}
      lines={[todayLabel(r), [resourceName, `${r.mine ? '내 예약' : '함께하는 예약'}${pending ? '' : ' 확정'}`].join(', ')]}
      onPress={() => router.push(`/clubs/${club.clubId}/reservations/${r.reservationId}`)}
    />
  );
}
