import { router } from 'expo-router';
import { View } from 'react-native';
import { messageOf } from '../api/errors';
import { MenuRow } from '../ui/blocks';
import { InfoRow, Sheet, SheetMenuRow, afterSheet, confirm, notify } from '../ui/kit';
import { useSetBlock } from './api';
import { TARGETS, type ReportTarget } from './labels';

/** 신고할 것. clubId는 부원 목록에서 회원을 신고할 때만, author는 탈퇴하지 않았고 내가 아닐 때만 */
export type Reportable = { type: ReportTarget; id: string; clubId?: string; author?: { userId: string; name?: string; /** 차단을 물을 때 앞에 덧붙일 말 */ blockNote?: string } };

/** 신고 · 차단 줄. 시트 안이면 onClose로 시트를 닫고, 화면에 바로 놓이면 onClose 없이 바로 연다. icons는 아이콘이 있는 줄 (부원 프로필) */
export function ReportRows({ target, icons, onClose, onBlocked }: { icons?: boolean; target: Reportable; onClose?: () => void; onBlocked?: () => void }) {
  const Line = onClose ? SheetMenuRow : InfoRow;
  const block = useSetBlock();
  const { author } = target;
  const report = (type: ReportTarget, id: string) => {
    const open = () => router.push({ pathname: '/report', params: { type, id, userId: author?.userId, clubId: target.clubId } });
    if (!onClose) return open();
    onClose();
    afterSheet(open);
  };
  const doBlock = async () => {
    if (!author || !(await confirmBlock(author.name, author.blockNote))) return;
    block.mutate(
      { userId: author.userId, on: true },
      {
        onError: (e) => notify('차단하지 못했어요', messageOf(e)),
        onSuccess: () => {
          onClose?.();
          onBlocked?.();
        },
      },
    );
  };
  if (icons) {
    return (
      <View>
        <MenuRow last={!author} icon="report" title="신고하기" onPress={() => report(target.type, target.id)} />
        {author ? <MenuRow last icon="shield" title="차단하기" onPress={() => !block.isPending && void doBlock()} /> : null}
      </View>
    );
  }
  return (
    <>
      <Line label={`${TARGETS[target.type]} 신고하기`} onPress={() => report(target.type, target.id)} />
      {author && target.type !== 'USER' ? <Line label="작성자 신고하기" onPress={() => report('USER', author.userId)} /> : null}
      {author ? <Line label={target.type === 'USER' ? '이 회원 차단하기' : '작성자 차단하기'} onPress={() => !block.isPending && void doBlock()} /> : null}
    </>
  );
}

/** 신고 · 차단만 있는 시트 */
export function ReportSheet({ title, ...rows }: { title: string; target: Reportable; onClose: () => void; onBlocked?: () => void }) {
  return (
    <Sheet title={title} onClose={rows.onClose}>
      <View>
        <ReportRows {...rows} />
        <SheetMenuRow last label="닫기" onPress={rows.onClose} />
      </View>
    </Sheet>
  );
}

/** 차단하기 전에 묻는 말 (confirm에 그대로 넘긴다) */
export const blockQuestion = (name?: string, note?: string) =>
  [name ? `${name}님을 차단할까요?` : '이 회원을 차단할까요?', `${note ? `${note} ` : ''}이 회원의 글과 댓글이 보이지 않고, 이 회원은 내 글에 댓글을 쓸 수 없어요. 상대에게 알리지 않아요. 프로필의 차단 목록에서 풀 수 있어요.`, '차단하기'] as const;

export const confirmBlock = (name?: string, note?: string) => confirm(...blockQuestion(name, note));
