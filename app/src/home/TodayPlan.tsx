import { router } from 'expo-router';
import type { AppliedEvent } from '../event/api';
import { daysOf } from '../event/when';
import type { Upcoming } from '../reservation/api';
import { STATUSES } from '../reservation/codes';
import { addDays, isToday, seoulDate, timeLabel, todayLabel, todaySeoul } from '../reservation/seoul';
import { Badge } from '../ui/kit';
import { PlanCard } from './PlanCard';

type Plan = { key: string; time: string; title: string; when: string; place: string; pending: boolean; href: `/${string}` };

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
  if (!plan) return <PlanCard title="오늘 일정이 없어요" />;
  return <PlanCard title={plan.title} badge={plan.pending ? <Badge small label={STATUSES.PENDING} tone="soft" /> : undefined} lines={[plan.when, plan.place]} onPress={() => router.push(plan.href as '/home')} />;
}
