import { isWeb } from '../auth/tokens';
import { StateText } from '../ui/blocks';
import { Avatar, Badge, Row } from '../ui/kit';

/** strong은 처리할 일, applied는 지금 되는 것, new는 새 소식 */
type Tone = 'strong' | 'applied' | 'new';
const STATE = { strong: 'hot', applied: 'able', new: 'text' } as const;

/** 동아리 한 줄 (목록 · 찾기 · 신청 · 내 활동). 오른쪽 상태는 하나. 앱은 글로, 웹은 배지로 */
export function ClubRow({ name, photo, sub, badge, tone, onPress }: { name: string; photo?: string | null; sub?: string; badge?: string; tone?: Tone; onPress?: () => void }) {
  const state = !badge ? null : isWeb ? <Badge label={badge} tone={tone === 'new' ? undefined : tone} /> : <StateText label={badge} tone={tone && STATE[tone]} />;
  return <Row plain lines={2} subLines={2} left={<Avatar uri={photo} name={name} size={44} />} title={name} sub={sub} right={state} onPress={onPress} />;
}

/** 모집할 때만 보이는 상태. 모집하지 않는 것은 따로 알리지 않는다 */
export const recruitBadge = (c: { recruiting: boolean }) => (c.recruiting ? ({ badge: '모집 중', tone: 'applied' } as const) : undefined);
