import { router } from 'expo-router';
import { isWeb } from '../auth/tokens';
import { ChipGroup } from '../ui/kit';

const KINDS = [
  { value: 'posts', label: isWeb ? '쓴 글' : '글' },
  { value: 'comments', label: isWeb ? '쓴 댓글' : '댓글' },
  { value: 'liked', label: '좋아요한 게시글' },
] as const;

/** 내 활동을 오가는 칩. 뒤로는 늘 내 활동이라 화면을 쌓지 않는다. 좋아요한 게시글은 웹에서만 보인다 */
export function ActivityChips({ clubId, on }: { clubId: string; on: (typeof KINDS)[number]['value'] }) {
  const kinds = isWeb ? KINDS : KINDS.filter((k) => k.value !== 'liked');
  return <ChipGroup options={kinds} selected={[on]} onPick={(to) => to !== on && router.replace(`/clubs/${clubId}/activity/${to}`)} />;
}
