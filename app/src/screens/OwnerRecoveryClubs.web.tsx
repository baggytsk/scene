import { useEffect, useState } from 'react';
import { useIsAdmin } from '../admin/AdminScreen';
import { useClubSearch } from '../club/api';
import { REGIONS } from '../club/codes';
import { AdminGate } from '../web/AdminGate';
import { Go } from '../web/Go';
import { Icon } from '../web/Icon';
import { Avatar, Empty, Failed, ListLoading } from '../web/parts';

/** 웹 동아리 소유자 바꾸기 1: 동아리 찾기 (서비스 관리자) */
export default function OwnerRecoveryClubs() {
  const admin = useIsAdmin();
  const [text, setText] = useState('');
  const [settled, setSettled] = useState('');
  useEffect(() => {
    const timer = setTimeout(() => setSettled(text.trim()), 300);
    return () => clearTimeout(timer);
  }, [text]);
  // 전체 검색과 같이 두 글자부터
  const q = [...settled].length < 2 ? '' : settled;
  const clubs = useClubSearch({ q }, admin && q !== '');
  const items = clubs.data?.pages.flatMap((p) => p.items ?? []) ?? [];
  return (
    <AdminGate title="동아리 소유자 바꾸기" current="/admin/owner-recovery">
      <div className="big-search" style={{ maxWidth: 560 }}>
        <Icon name="search" size={18} />
        <input
          value={text}
          onChange={(e) => setText(e.target.value)}
          placeholder="동아리 이름"
          aria-label="동아리 이름"
          maxLength={30}
          autoCorrect="off"
        />
      </div>
      {!q ? (
        <Empty icon="landmark" title="동아리를 찾아 주세요">
          두 글자부터 찾아요. 소유자가 정지됐거나 연락이 끊긴 동아리의 소유자를 바꿔요.
        </Empty>
      ) : clubs.isPending ? (
        <ListLoading what="동아리를" />
      ) : !clubs.data ? (
        <Failed error={clubs.error} onRetry={() => void clubs.refetch()} />
      ) : !items.length ? (
        <Empty icon="search" title="찾는 동아리가 없어요" />
      ) : (
        <>
          <div className="menu-list" style={{ marginTop: 16 }}>
            {items.map((c) => (
              <Go key={c.clubId} className="menu-row" href={`/admin/owner-recovery/${c.clubId}`}>
                <Avatar url={c.coverPhoto?.thumbUrl} name={c.name} />
                <span className="menu-main">
                  <b>{c.name}</b>
                  <span>{[c.school?.name, REGIONS[c.region]].filter(Boolean).join(', ')}</span>
                </span>
                <Icon name="next" size={16} />
              </Go>
            ))}
          </div>
          {clubs.hasNextPage ? (
            <div className="list-foot">
              <button className="secondary" type="button" disabled={clubs.isFetchingNextPage} onClick={() => void clubs.fetchNextPage()}>
                더보기
              </button>
            </div>
          ) : null}
        </>
      )}
    </AdminGate>
  );
}
