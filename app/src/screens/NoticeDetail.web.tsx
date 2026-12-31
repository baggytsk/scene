import { router, useLocalSearchParams } from 'expo-router';
import { messageOf } from '../api/errors';
import { useMe } from '../auth/session';
import { isGone } from '../board/labels';
import { publishedLabel, useNotice, useNoticeActions } from '../notice/api';
import { goBackOr } from '../ui/kit';
import { ask, toast } from '../web/dialog';
import { Go } from '../web/Go';
import { Page } from '../web/Page';
import { Empty, Failed, ListLoading } from '../web/parts';

const LIST = '/notifications?tab=notice';

/** 주소 끝에 붙은 문장 부호는 주소가 아니다 (앱 NoticeBody와 같은 규칙) */
const LINK = /(https?:\/\/[^\s]*[^\s.,)\]'"])/;

/** 웹 서비스 공지 하나. 로그인하지 않아도 읽는다. 관리자는 여기서 고치고 내린다 */
export default function NoticeDetail() {
  const { noticeId } = useLocalSearchParams<{ noticeId: string }>();
  const notice = useNotice(noticeId);
  const admin = !!useMe().data?.serviceAdmin;
  const { remove } = useNoticeActions();
  const back = () => goBackOr(LIST);

  if (notice.isPending) {
    return (
      <Page title="공지">
        <div className="narrow">
          <ListLoading what="공지를" />
        </div>
      </Page>
    );
  }
  const n = notice.data;
  if (!n) {
    return (
      <Page title="공지">
        <div className="narrow">
          {isGone(notice.error) ? (
            <Empty
              icon="megaphone"
              title="볼 수 없는 공지예요"
              action={
                <Go className="secondary" href={LIST} how="navigate">
                  전체 공지 보기
                </Go>
              }
            >
              내렸거나 없는 공지예요.
            </Empty>
          ) : (
            <Failed error={notice.error} onRetry={() => void notice.refetch()} />
          )}
        </div>
      </Page>
    );
  }

  const takeDown = async () => {
    if (!(await ask('공지를 내릴까요?', '아무도 볼 수 없게 되고 다시 올릴 수 없어요. 약관이 바뀌는 공지는 시행일이 지날 때까지 두어야 해요.', '내리기', 'danger'))) return;
    try {
      await remove.mutateAsync(n.noticeId);
      back();
    } catch (e) {
      toast(messageOf(e));
    }
  };

  return (
    <Page title={n.title}>
      <article className="narrow">
        <div className="page-head">
          {n.important ? (
            <p style={{ marginBottom: 12 }}>
              <span className="badge dark">중요</span>
            </p>
          ) : null}
          <h1>{n.title}</h1>
          <p>{publishedLabel(n.publishedAt) + (n.editedAt ? `, ${publishedLabel(n.editedAt)}에 고침` : '')}</p>
        </div>
        <div className="prose" style={{ lineHeight: 1.7 }}>
          {n.body.split(LINK).map((part, i) =>
            i % 2 ? (
              <a key={i} href={part} target="_blank" rel="noopener noreferrer">
                {part}
              </a>
            ) : (
              part
            ),
          )}
        </div>
        {admin ? (
          <div className="actions" style={{ marginTop: 40 }}>
            {n.important ? (
              <p className="hint" style={{ flexBasis: '100%' }}>
                중요 공지는 고칠 수 없어요. 틀렸으면 내리고 새로 올려 주세요.
              </p>
            ) : (
              <button className="secondary" type="button" onClick={() => router.push(`/admin/notices/${n.noticeId}`)}>
                공지 고치기
              </button>
            )}
            <button className="secondary" type="button" disabled={remove.isPending} onClick={() => void takeDown()}>
              공지 내리기
            </button>
          </div>
        ) : null}
        <p style={{ marginTop: 32 }}>
          <Go href={LIST}>전체 공지 보기</Go>
        </p>
      </article>
    </Page>
  );
}
