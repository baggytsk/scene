import { Avatar, Badge, Row } from '../ui/kit';

/** 동아리 한 줄 (목록 · 찾기 · 신청 · 내 활동). 배지는 하나 */
export function ClubRow({ name, photo, sub, badge, tone, onPress }: { name: string; photo?: string | null; sub?: string; badge?: string; tone?: 'strong' | 'applied'; onPress?: () => void }) {
  return <Row plain lines={2} subLines={2} left={<Avatar uri={photo} name={name} size={44} />} title={name} sub={sub} right={badge ? <Badge label={badge} tone={tone} /> : null} onPress={onPress} />;
}

/** 모집할 때만 보이는 배지. 모집하지 않는 것은 따로 알리지 않는다 */
export const recruitBadge = (c: { recruiting: boolean }) => (c.recruiting ? ({ badge: '모집 중', tone: 'applied' } as const) : undefined);
