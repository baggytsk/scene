import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { useIsAdmin } from '../admin/AdminScreen';
import { useOwnerRecovery, useRecoverOwner } from '../admin/api';
import { messageOf } from '../api/errors';
import { monthDay } from '../reservation/seoul';
import { goBackOr } from '../ui/kit';
import { AdminGate } from '../web/AdminGate';
import { ask, toast } from '../web/dialog';
import { Go } from '../web/Go';
import { Icon } from '../web/Icon';
import { Empty, Failed, ListLoading } from '../web/parts';

const MAX_REASON = 200;
/** 활동 중은 적지 않는다 */
const STATUS: Record<string, string> = { SUSPENDED: '정지됨', WITHDRAWAL_PENDING: '탈퇴 대기', WITHDRAWN: '탈퇴함' };

/** 웹 동아리 소유자 바꾸기 2: 지금 소유자를 보고 새 소유자를 고른다. 사유는 반드시 적는다 */
export default function OwnerRecovery() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const query = useOwnerRecovery(clubId, useIsAdmin());
  const recover = useRecoverOwner(clubId);
  const [to, setTo] = useState<string>();
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string>();
  const data = query.data;
  const target = data?.candidates.find((c) => c.userId === to);

  const submit = async () => {
    if (!data || !target) return;
    const ok = await ask(
      '소유자를 바꿀까요?',
      `${target.nickname}님이 '${data.clubName}'의 소유자가 돼요. 이전 소유자와 운영진에게 알림이 가요.`,
      '바꾸기',
    );
    if (!ok) return;
    setError(undefined);
    try {
      await recover.mutateAsync({ newOwnerId: target.userId, currentOwnerId: data.owner.userId, reason });
      goBackOr('/admin/owner-recovery');
      toast(`소유자를 바꿨어요. 이제 ${target.nickname}님이 '${data.clubName}'의 소유자예요.`);
    } catch (e) {
      setError(messageOf(e));
    }
  };

  return (
    <AdminGate title="동아리 소유자 바꾸기" current="/admin/owner-recovery">
      {query.isPending ? (
        <ListLoading what="동아리를" />
      ) : !data ? (
        <Failed error={query.error} onRetry={() => void query.refetch()} />
      ) : (
        <div className="form-col" style={{ margin: 0 }}>
          <h2 style={{ fontSize: 24, marginBottom: 16 }}>{data.clubName}</h2>
          <dl className="kvs">
            <div className="kv">
              <dt>지금 소유자</dt>
              <dd>{data.owner.nickname}</dd>
            </div>
            {STATUS[data.owner.status] ? (
              <div className="kv">
                <dt>상태</dt>
                <dd>{STATUS[data.owner.status]}</dd>
              </div>
            ) : null}
            <div className="kv">
              <dt>마지막 접속</dt>
              <dd>{data.owner.lastSeen ? `${Number(data.owner.lastSeen.slice(0, 4))}년 ${monthDay(data.owner.lastSeen)}` : '접속 기록이 남아 있지 않아요'}</dd>
            </div>
          </dl>
          <p style={{ marginTop: 16 }}>
            <Go href={`/admin/club-name/${clubId}`}>동아리 이름 기록과 바로잡기</Go>
          </p>
          <section aria-label="새 소유자" style={{ marginTop: 32 }}>
            <div className="section-head">
              <h2>새 소유자</h2>
            </div>
            {!data.candidates.length ? (
              <Empty icon="club" title="넘길 부원이 없어요">
                활동 중인 다른 부원이 있어야 바꿀 수 있어요.
              </Empty>
            ) : (
              <>
                <div role="radiogroup" aria-label="새 소유자">
                  {data.candidates.map((c) => (
                    <button
                      key={c.userId}
                      className="radio-row"
                      type="button"
                      role="radio"
                      aria-checked={c.userId === to}
                      onClick={() => setTo(c.userId)}
                    >
                      <span>
                        {c.nickname} <span style={{ color: 'var(--muted)', fontWeight: 500 }}>{c.roleName}</span>
                      </span>
                      {c.userId === to ? <Icon name="check" size={18} /> : null}
                    </button>
                  ))}
                </div>
                <p className="hint">{data.staffOnly ? '동아리를 관리할 수 있는 운영진만 나와요.' : '운영진이 없어 부원 모두가 나와요.'}</p>
              </>
            )}
          </section>
          {data.candidates.length ? (
            <>
              <label className="field" style={{ marginTop: 24 }}>
                <span>바꾸는 이유 (필수)</span>
                <textarea
                  className="input"
                  value={reason}
                  onChange={(e) => setReason(e.target.value)}
                  maxLength={MAX_REASON}
                  rows={4}
                  aria-describedby="owner-reason-hint"
                />
                <span className="hint" id="owner-reason-hint">
                  서비스 관리 기록에만 남아요. 동아리에는 보이지 않아요.
                </span>
              </label>
              {error ? (
                <p className="err" role="alert">
                  {error}
                </p>
              ) : null}
              <div className="actions">
                <button className="primary" type="button" disabled={!target || !reason.trim() || recover.isPending} onClick={() => void submit()}>
                  {recover.isPending ? '바꾸는 중' : '소유자 바꾸기'}
                </button>
              </div>
            </>
          ) : null}
        </div>
      )}
    </AdminGate>
  );
}
