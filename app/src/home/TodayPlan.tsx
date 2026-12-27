import { router } from 'expo-router';
import { Pressable, StyleSheet, View } from 'react-native';
import type { AppliedEvent } from '../event/api';
import { daysOf } from '../event/when';
import type { Upcoming } from '../reservation/api';
import { STATUSES } from '../reservation/codes';
import { addDays, seoulDate, timeLabel, todaySeoul } from '../reservation/seoul';
import { Badge, Icon, Text } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';

type Plan = { key: string; time: string; title: string; when: string; place: string; pending: boolean; href: `/${string}` };

/** 오늘 연습 예약과 오늘 신청한 행사 중 먼저 시작하는 것 */
export function todayPlan(reservations: Upcoming[], events: AppliedEvent[]): Plan | undefined {
  const today = todaySeoul();
  const plans: Plan[] = [
    ...reservations
      .filter(({ reservation: r }) => seoulDate(r.startsAt) === today)
      .map(({ reservation: r, club, resourceName }) => ({
        key: r.reservationId,
        time: timeLabel(r.startsAt),
        title: r.memo || '연습실 예약',
        when: `오늘 ${timeLabel(r.startsAt)}`,
        place: `${club.name} ${resourceName}`,
        pending: r.status === 'PENDING',
        href: `/clubs/${club.clubId}/reservations/${r.reservationId}` as const,
      })),
    ...events
      // 매주 하는 수업은 endsAt이 첫 수업의 끝이다
      .filter((e) => e.status === 'PUBLISHED' && (e.weekly || Date.parse(e.endsAt) > Date.now()) && daysOf(e, today, addDays(today, 1)).length)
      .map((e) => {
        const unknown = 'source' in e && e.source?.timeKnown === 'DATE_ONLY';
        return {
          key: e.eventId,
          // 시각을 모르면 맨 뒤로
          time: unknown ? '99:99' : timeLabel(e.startsAt),
          title: e.title,
          when: unknown ? '오늘, 시간 미정' : `오늘 ${timeLabel(e.startsAt)}`,
          place: e.placeName,
          pending: false,
          href: `/events/${e.eventId}` as const,
        };
      }),
  ];
  return plans.sort((a, b) => a.time.localeCompare(b.time))[0];
}

/** 홈의 오늘 카드. 없으면 한 줄 */
export function TodayPlan({ plan }: { plan?: Plan }) {
  const clock = (
    <View style={styles.clock}>
      <Icon name="clock" size={26} color={color.subStrong} />
    </View>
  );
  if (!plan) {
    return (
      <View style={styles.card}>
        {clock}
        <Text style={[type.rowTitle, { flex: 1 }]}>오늘 일정이 없어요</Text>
      </View>
    );
  }
  return (
    <Pressable accessibilityRole="button" onPress={() => router.push(plan.href as '/home')} style={({ pressed }) => [styles.card, pressed && { opacity: 0.7 }]}>
      {clock}
      <View style={{ flex: 1 }}>
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.sm }}>
          <Text style={[type.rowTitle, { flexShrink: 1 }]} numberOfLines={1}>
            {plan.title}
          </Text>
          {plan.pending ? <Badge small label={STATUSES.PENDING} tone="soft" /> : null}
        </View>
        <Text style={[type.rowSub, { color: color.sub }]}>{plan.when}</Text>
        <Text style={[type.rowSub, { color: color.sub }]} numberOfLines={1}>
          {plan.place}
        </Text>
      </View>
      <Icon name="next" size={size.iconSm} />
    </Pressable>
  );
}

const styles = StyleSheet.create({
  card: { flexDirection: 'row', alignItems: 'center', gap: 14, minHeight: 94, borderRadius: radius.sheet, backgroundColor: color.surface, paddingHorizontal: space.xl, paddingVertical: space.lg },
  clock: { width: 54, height: 54, borderRadius: radius.pill, backgroundColor: color.fill, alignItems: 'center', justifyContent: 'center' },
});
