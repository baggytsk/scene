import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { useIsAdmin } from '../admin/AdminScreen';
import { messageOf } from '../api/errors';
import { useHandleReport, useLiftSuspension, useReportDetail, type ReportDetail } from '../report/api';
import { LENGTHS, REASONS, TARGETS, suspendedUntil, type SuspensionLength } from '../report/labels';
import { label } from '../reservation/seoul';
import { goBackOr } from '../ui/kit';
import { AdminGate } from '../web/AdminGate';
import { ask, toast } from '../web/dialog';
import { Go } from '../web/Go';
import { Icon } from '../web/Icon';
import { Failed, ListLoading } from '../web/parts';

const STATES = { SAME: '신고 당시 그대로', CHANGED: '신고 뒤에 고쳐짐', REMOVED: '지워짐' } as const;
const ACCOUNTS = { ACTIVE: '이용 중', SUSPENDED: '이용 정지 중', WITHDRAWAL_PENDING: '탈퇴 대기 중', WITHDRAWN: '탈퇴함' } as const;
const REMOVES = {
  POST: '글을 지워요',
  POST_COMMENT: '댓글을 지워요',
  EVENT: '행사를 지우고 신청자에게 취소를 알려요',
  EVENT_COMMENT: '댓글을 지워요',
  CLUB: '동아리 소개와 대표 사진을 비워요',
  USER: '닉네임을 임시 닉네임으로 바꾸고 소개와 사진을 비워요',
} as const;

/** 웹 신고 상세 (서비스 관리자). 신고한 사람은 보이지 않는다 */
export default function AdminReportDetail() {
  const { reportId } = useLocalSearchParams<{ reportId: string }>();
  const admin = useIsAdmin();
  const report = useReportDetail(reportId, admin);
  return (
    <AdminGate title="신고 상세" current="/admin/reports">
      {admin && report.isPending ? (
        <ListLoading what="신고를" />
      ) : !report.data ? (
        <Failed error={report.error} onRetry={() => void report.refetch()} />
      ) : (
        <Detail key={report.data.status} report={report.data} />
      )}
    </AdminGate>
  );
}

function Detail({ report: r }: { report: ReportDetail }) {
  const handle = useHandleReport(r.reportId);
  const lift = useLiftSuspension();
  const [remove, setRemove] = useState(false);
  const [length, setLength] = useState<SuspensionLength>();
  const [error, setError] = useState<string>();
  const { author } = r;
  const canRemove = r.contentState !== 'REMOVED';
  const canSuspend = !author.serviceAdmin && author.status !== 'WITHDRAWN';
  const open = r.status === 'OPEN';
  const back = () => goBackOr('/admin/reports');

  const submit = async (dismiss: boolean) => {
    const plan = [remove && REMOVES[r.targetType], length && `${LENGTHS[length]} 이용 정지해요`].filter(Boolean).join('. ');
    const asked = dismiss
      ? await ask('신고를 반려할까요?', '아무것도 바꾸지 않고 닫아요.', '반려하기')
      : await ask('이대로 처리할까요?', `${plan}. 지운 내용은 되돌릴 수 없어요.`, '처리하기', remove ? 'danger' : 'primary');
    if (!asked) return;
    setError(undefined);
    try {
      await handle.mutateAsync(dismiss ? 'DISMISS' : { removeContent: remove, suspension: length });
      back();
    } catch (e) {
      setError(messageOf(e));
    }
  };
  const doLift = async (suspensionId: string) => {
    if (!(await ask('이용 정지를 풀까요?', '바로 다시 이용할 수 있어요. 취소된 행사 신청은 돌아오지 않아요.', '정지 풀기'))) return;
    lift.mutate(suspensionId, { onError: () => toast('정지를 풀지 못했어요') });
  };

  return (
    <div>
      <div className="page-head">
        <h2 style={{ fontSize: 24 }}>{`${TARGETS[r.targetType]} 신고`}</h2>
        <p>{[r.clubName, STATES[r.contentState]].filter(Boolean).join(', ')}</p>
      </div>
      {r.handling ? (
        <div className="panel" style={{ marginBottom: 24 }}>
          <h2>{r.status === 'DISMISSED' ? '반려했어요' : r.handling.contentRemoved ? '내용을 지웠어요' : '이용을 정지했어요'}</h2>
          <p className="hint">{`${r.handling.handler ?? '(탈퇴한 회원)'}, ${label(r.handling.handledAt)}`}</p>
        </div>
      ) : null}
      <section aria-label={`신고 ${r.entries.length}건`}>
        <div className="section-head">
          <h2>{`신고 ${r.entries.length}건`}</h2>
        </div>
        <div style={{ display: 'grid', gap: 16 }}>
          {r.entries.map((e, i) => (
            <article className="panel" key={i}>
              <h3>{REASONS[e.reason]}</h3>
              <p className="hint">{[label(e.createdAt), e.detail].filter(Boolean).join('\n')}</p>
              <p className="ctx-label" style={{ marginTop: 16 }}>
                신고 당시 내용
              </p>
              <div className="prose" style={{ lineHeight: 1.7 }}>
                {e.text || '(글 없음)'}
              </div>
              {e.photos.length ? (
                <div style={{ display: 'flex', gap: 12, flexWrap: 'wrap', marginTop: 16 }}>
                  {e.photos.map((url) => (
                    <a key={url} href={url} target="_blank" rel="noopener noreferrer" aria-label="신고 당시 사진 크게 보기">
                      <img src={url} alt="신고 당시 사진" loading="lazy" style={{ width: 160, height: 160, objectFit: 'cover', borderRadius: 12 }} />
                    </a>
                  ))}
                </div>
              ) : null}
            </article>
          ))}
        </div>
      </section>
      <section aria-label={r.targetType === 'CLUB' ? '소유자' : '작성자'} style={{ marginTop: 40 }}>
        <div className="section-head">
          <h2>{r.targetType === 'CLUB' ? '소유자' : '작성자'}</h2>
        </div>
        <dl className="kvs">
          <div className="kv">
            <dt>닉네임</dt>
            <dd>{author.nickname ?? '(탈퇴한 회원)'}</dd>
          </div>
          <div className="kv">
            <dt>계정</dt>
            <dd>{author.serviceAdmin ? '서비스 관리자' : ACCOUNTS[author.status]}</dd>
          </div>
          <div className="kv">
            <dt>최근 90일 처리된 신고</dt>
            <dd>{`${author.recentHandled}건`}</dd>
          </div>
          {author.suspensions.map((s) => (
            <div className="kv" key={s.suspensionId}>
              <dt>{`정지, ${REASONS[s.reason]}`}</dt>
              <dd>
                {s.liftedAt ? `${label(s.liftedAt)}에 풀림` : suspendedUntil(s.endsAt)}
                {s.fromThisReport && !s.liftedAt ? (
                  <>
                    {' '}
                    <button className="secondary" type="button" disabled={lift.isPending} onClick={() => void doLift(s.suspensionId)}>
                      정지 풀기
                    </button>
                  </>
                ) : null}
              </dd>
            </div>
          ))}
        </dl>
        {r.targetClubId ? (
          <p style={{ marginTop: 16 }}>
            <Go href={`/admin/club-name/${r.targetClubId}`}>동아리 이름 기록과 바로잡기</Go>
          </p>
        ) : null}
      </section>
      {open ? (
        <section aria-label="처리 방법" style={{ marginTop: 40 }}>
          <div className="section-head">
            <h2>처리 방법</h2>
          </div>
          {canRemove ? (
            <button className="check-row" type="button" role="checkbox" aria-checked={remove} onClick={() => setRemove((v) => !v)}>
              <span className="check-box">{remove ? <Icon name="check" size={14} /> : null}</span>
              <span className="check-main">
                <b>내용 지우기</b>
                <span>{REMOVES[r.targetType]}</span>
              </span>
            </button>
          ) : (
            <p className="hint">이미 지워져서 지울 내용이 없어요.</p>
          )}
          {canSuspend ? (
            <div style={{ marginTop: 24 }}>
              <p style={{ fontWeight: 600, marginBottom: 12 }}>이용 정지</p>
              <div className="chips" role="group" aria-label="정지 기간">
                {(Object.keys(LENGTHS) as SuspensionLength[]).map((value) => (
                  <button
                    key={value}
                    className="chip"
                    type="button"
                    aria-pressed={length === value}
                    onClick={() => setLength((now) => (now === value ? undefined : value))}
                  >
                    <Icon name="check" size={14} />
                    {LENGTHS[value]}
                  </button>
                ))}
              </div>
              <p className="hint">
                {length === 'PERMANENT'
                  ? '모든 기기에서 로그아웃되고, 행사 신청과 직접 연 개인 행사가 취소돼요.'
                  : '모든 기기에서 로그아웃되고, 시작 전 행사 신청이 취소돼요.'}
              </p>
            </div>
          ) : (
            <p className="hint" style={{ marginTop: 16 }}>
              {author.serviceAdmin ? '서비스 관리자는 정지할 수 없어요.' : '탈퇴한 회원이라 정지할 수 없어요.'}
            </p>
          )}
          {error ? (
            <p className="err" role="alert">
              {error}
            </p>
          ) : null}
          <div className="actions">
            <button className="secondary" type="button" disabled={handle.isPending} onClick={() => void submit(true)}>
              반려하기
            </button>
            <button className="primary" type="button" disabled={(!remove && !length) || handle.isPending} onClick={() => void submit(false)}>
              {handle.isPending ? '처리하는 중' : '처리하기'}
            </button>
          </div>
        </section>
      ) : null}
    </div>
  );
}
