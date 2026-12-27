import { router } from 'expo-router';
import { messageOf } from '../api/errors';
import { MenuRow } from '../ui/blocks';
import { confirm, notify } from '../ui/kit';
import { useLeave } from './api';

/** '동아리 나가기' 줄. 소유자에게는 보이지 않는다 (먼저 소유자를 넘겨야 한다) */
export function LeaveRow({ clubId }: { clubId: string }) {
  const leave = useLeave(clubId);
  const ask = async () => {
    if (!(await confirm('동아리에서 나갈까요?', '예약과 게시판을 더 이상 볼 수 없어요. 쓴 글과 댓글은 남아요.', '나가기'))) return;
    try {
      await leave.mutateAsync();
      router.dismissTo('/club');
    } catch (e) {
      notify('나가지 못했어요', messageOf(e));
    }
  };
  return <MenuRow last icon="close" title="동아리 나가기" onPress={() => !leave.isPending && void ask()} />;
}
