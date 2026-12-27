import { router } from 'expo-router';
import { ChipGroup } from '../ui/kit';

const KINDS = [
  { value: 'posts', label: '글' },
  { value: 'comments', label: '댓글' },
] as const;

/** 내가 쓴 글과 댓글을 오가는 칩. 뒤로는 늘 내 활동이라 화면을 쌓지 않는다 */
export function ActivityChips({ clubId, on }: { clubId: string; on: (typeof KINDS)[number]['value'] }) {
  return <ChipGroup options={KINDS} selected={[on]} onPick={(to) => to !== on && router.replace(`/clubs/${clubId}/activity/${to}`)} />;
}
