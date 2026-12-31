import { ago } from '../reservation/seoul';
import { Go } from '../web/Go';
import { Empty, Failed, ListLoading } from '../web/parts';
import { useNotices } from './api';

/** 웹 알림함 '전체 공지'. 게스트도 본다 */
export function NoticeList() {
  const list = useNotices();
  if (list.isPending) return <ListLoading what="공지를" />;
  if (!list.data) return <Failed error={list.error} onRetry={() => void list.refetch()} />;
  const items = list.data.pages.flatMap((p) => p.items);
  if (!items.length) return <Empty icon="megaphone" title="아직 공지가 없어요">서비스 점검이나 약관이 바뀌는 소식을 여기에 알려드려요.</Empty>;
  return (
    <>
      <div className="notif-list">
        {items.map((n) => (
          <Go key={n.noticeId} className="notif-row" href={`/notices/${n.noticeId}`}>
            <span className="notif-main">
              <b>{n.title}</b>
              <span>{ago(n.publishedAt)}</span>
            </span>
            {n.important ? <span className="badge dark">중요</span> : null}
          </Go>
        ))}
      </div>
      {list.hasNextPage ? (
        <div className="list-foot">
          <button className="secondary" type="button" disabled={list.isFetchingNextPage} onClick={() => void list.fetchNextPage()}>
            더보기
          </button>
        </div>
      ) : null}
    </>
  );
}
