import { router } from 'expo-router';
import { Pressable, View } from 'react-native';
import type { AppliedEvent } from '../event/api';
import { daysOf } from '../event/when';
import type { Upcoming } from '../reservation/api';
import { STATUSES } from '../reservation/codes';
import { addDays, dayLabel, isToday, seoulDate, timeLabel, todayLabel, todaySeoul } from '../reservation/seoul';
import { Text, useStacked } from '../ui/kit';
import { color, space, type } from '../ui/tokens';

type Plan = { key: string; time: string; title: string; when: string; place: string; pending: boolean; href: `/${string}` };

/** 시각을 모르는 행사. 맨 뒤로 간다 */
const UNKNOWN = '99:99';

/** 오늘 연습 예약과 오늘 신청한 행사 중 먼저 시작하는 것 */
export function todayPlan(reservations: Upcoming[], events: AppliedEvent[]): Plan | undefined {
  const today = todaySeoul();
  const plans: Plan[] = [
    ...reservations
      .filter(({ reservation: r }) => isToday(r))
      .map(({ reservation: r, club, resourceName }) => ({
        key: r.reservationId,
        // 어제 시작한 것은 맨 앞
        time: seoulDate(r.startsAt) < today ? '' : timeLabel(r.startsAt),
        title: r.memo || '연습실 예약',
        when: todayLabel(r),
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
          time: unknown ? UNKNOWN : timeLabel(e.startsAt),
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

/** 홈의 오늘: 날짜와 큰 시각, 그 옆에 이름과 곳. 없으면 한 줄 */
export function TodayPlan({ plan }: { plan?: Plan }) {
  const under = useStacked();
  const date = <Text style={[type.caption, { color: color.sub }]}>{dayLabel(todaySeoul())}</Text>;
  if (!plan) {
    return (
      <View style={{ gap: 2 }}>
        {date}
        <Text style={type.personName}>오늘은 일정이 없어요</Text>
      </View>
    );
  }
  // 어제 시작했거나 시각을 모르면 큰 시각 대신 설명에 적는다
  const clock = /^\d\d:\d\d$/.test(plan.time) && plan.time !== UNKNOWN ? plan.time : undefined;
  return (
    <Pressable accessibilityRole="button" onPress={() => router.push(plan.href as '/home')} style={({ pressed }) => [{ gap: space.xs }, pressed && { opacity: 0.7 }]}>
      {date}
      <View style={under ? undefined : { flexDirection: 'row', alignItems: 'center', gap: space.lg }}>
        {clock ? <Text style={type.clock}>{clock}</Text> : null}
        <View style={!under && { flex: 1 }}>
          <Text style={type.rowTitle} numberOfLines={2}>
            {plan.title}
          </Text>
          <Text style={[type.rowSub, { color: color.sub }]}>{[clock ? undefined : plan.when, plan.place, plan.pending ? STATUSES.PENDING : undefined].filter(Boolean).join(', ')}</Text>
        </View>
      </View>
    </Pressable>
  );
}
