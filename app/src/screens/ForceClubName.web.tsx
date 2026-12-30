import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { useIsAdmin } from '../admin/AdminScreen';
import { useClubNames, useForceClubName } from '../admin/api';
import { messageOf } from '../api/errors';
import { label } from '../reservation/seoul';
import { AdminGate } from '../web/AdminGate';
import { ask, toast } from '../web/dialog';
import { Failed, ListLoading } from '../web/parts';

/** 웹 동아리 이름 바로잡기 (서비스 관리자). 이유를 꼭 적는다 */
export default function ForceClubName() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const query = useClubNames(clubId, useIsAdmin());
  const force = useForceClubName(clubId);
  const [name, setName] = useState('');
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string>();
  const data = query.data;
  const next = name.trim();

  const submit = async () => {
    if (!data || !(await ask('동아리 이름을 바꿀까요?', `${data.name}에서 ${next}로 바꿔요. 소유자와 부원에게 알림이 가요.`, '바꾸기'))) return;
    setError(undefined);
    try {
      await force.mutateAsync({ name: next, seenName: data.name, reason });
      setName('');
      setReason('');
      toast('이름을 바꿨어요');
    } catch (e) {
      setError(messageOf(e));
    }
  };

  return (
    <AdminGate title="동아리 이름 바로잡기" current="/admin/owner-recovery">
      {query.isPending ? (
        <ListLoading what="동아리를" />
      ) : !data ? (
        <Failed error={query.error} onRetry={() => void query.refetch()} />
      ) : (
        <div className="form-col" style={{ margin: 0 }}>
          <h2 style={{ fontSize: 24, marginBottom: 20 }}>{data.name}</h2>
          <label className="field">
            <span>새 이름</span>
            <input className="input" value={name} onChange={(e) => setName(e.target.value)} placeholder="2~30자" maxLength={30} />
          </label>
          <label className="field">
            <span>바꾸는 이유 (필수)</span>
            <textarea
              className="input"
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              maxLength={200}
              rows={4}
              aria-describedby="club-name-reason-hint"
            />
            <span className="hint" id="club-name-reason-hint">
              서비스 관리 기록에만 남고 1년 뒤 지워져요. 동아리에는 보이지 않아요.
            </span>
          </label>
          {error ? (
            <p className="err" role="alert">
              {error}
            </p>
          ) : null}
          <div className="actions">
            <button
              className="primary"
              type="button"
              disabled={next.length < 2 || next === data.name || !reason.trim() || force.isPending}
              onClick={() => void submit()}
            >
              {force.isPending ? '바꾸는 중' : '이름 바꾸기'}
            </button>
          </div>
          <section aria-label="최근 바꾼 기록" style={{ marginTop: 40 }}>
            <div className="section-head">
              <h2>최근 바꾼 기록</h2>
            </div>
            {data.changes.length ? (
              <div className="menu-list">
                {data.changes.map((c, i) => (
                  <div className="menu-row" key={i}>
                    <span className="menu-main">
                      <b>{`${c.before}에서 ${c.after}로`}</b>
                      <span>
                        {[label(c.createdAt), c.byAdmin ? `서비스 관리자 ${c.actorNickname ?? '(탈퇴한 회원)'}` : (c.actorNickname ?? '(탈퇴한 회원)'), c.reason]
                          .filter(Boolean)
                          .join(', ')}
                      </span>
                    </span>
                  </div>
                ))}
              </div>
            ) : (
              <p className="hint">이름을 바꾼 적이 없어요.</p>
            )}
          </section>
        </div>
      )}
    </AdminGate>
  );
}
