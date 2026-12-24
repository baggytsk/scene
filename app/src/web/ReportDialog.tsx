import { router } from 'expo-router';
import { messageOf } from '../api/errors';
import { useSetBlock } from '../report/api';
import { TARGETS, type ReportTarget } from '../report/labels';
import { blockQuestion, type Reportable } from '../report/ReportMenu';
import { Dialog, ask, toast } from './dialog';

/** 신고 · 차단 고르기. 사유는 신고 화면(/report)에서 적는다 */
export function ReportDialog({ title, target, onClose }: { title: string; target: Reportable; onClose: () => void }) {
  const block = useSetBlock();
  const { author } = target;
  const report = (type: ReportTarget, id: string) => {
    onClose();
    router.push({ pathname: '/report', params: { type, id, userId: author?.userId, clubId: target.clubId } });
  };
  const doBlock = async () => {
    if (!author || !(await ask(...blockQuestion(author.name)))) return;
    block.mutate(
      { userId: author.userId, on: true },
      {
        onError: (e) => toast(messageOf(e)),
        onSuccess: () => {
          onClose();
          toast('차단했어요');
        },
      },
    );
  };
  return (
    <Dialog stack title={title} onClose={onClose}>
      <button className="secondary" type="button" onClick={() => report(target.type, target.id)}>
        {`${TARGETS[target.type]} 신고하기`}
      </button>
      {author ? (
        <>
          <button className="secondary" type="button" onClick={() => report('USER', author.userId)}>
            작성자 신고하기
          </button>
          <button className="secondary" type="button" disabled={block.isPending} onClick={doBlock}>
            작성자 차단하기
          </button>
        </>
      ) : null}
      <button className="textbtn" type="button" onClick={onClose}>
        닫기
      </button>
    </Dialog>
  );
}
