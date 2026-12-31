import { router, useLocalSearchParams } from 'expo-router';
import { useState, type FormEvent } from 'react';
import { ApiError, messageOf } from '../api/errors';
import { useReport, useSetBlock } from '../report/api';
import { REASONS, TARGETS, type ReportReason, type ReportTarget } from '../report/labels';
import { blockQuestion } from '../report/ReportMenu';
import { ask, toast } from '../web/dialog';
import { Icon } from '../web/Icon';
import { Page } from '../web/Page';
import { Empty } from '../web/parts';

const REASON_CODES = Object.keys(REASONS) as ReportReason[];

/** 웹 신고하기: 사유 고르기, 설명, 접수. 사유를 고르기 전에는 신고하기가 비활성이다 */
export default function Report() {
  const { type, id, clubId, userId } = useLocalSearchParams<{ type: ReportTarget; id: string; clubId?: string; userId?: string }>();
  const report = useReport();
  const block = useSetBlock();
  const [reason, setReason] = useState<ReportReason>();
  const [detail, setDetail] = useState('');

  if (!id || !(type in TARGETS)) {
    return (
      <Page title="신고하기">
        <div className="form-col">
          <Empty icon="report" title="신고할 내용을 찾지 못했어요" />
        </div>
      </Page>
    );
  }
  if (report.isSuccess) {
    const doBlock = async () => {
      if (!userId || !(await ask(...blockQuestion()))) return;
      block.mutate({ userId, on: true }, { onError: (e) => toast(messageOf(e)) });
    };
    return (
      <Page title="신고하기">
        <div className="form-col">
          <Empty
            icon="check"
            title="신고가 접수됐어요"
            action={
              <>
                {userId ? (
                  block.isSuccess ? (
                    <button className="secondary" type="button" disabled>차단했어요</button>
                  ) : (
                    <button className="secondary" type="button" disabled={block.isPending} onClick={() => void doBlock()}>이 회원 차단하기</button>
                  )
                ) : null}
                <button className="primary" type="button" onClick={() => router.back()}>확인</button>
              </>
            }
          >
            24시간 안에 확인할게요.
          </Empty>
        </div>
      </Page>
    );
  }

  const needsDetail = reason === 'OTHER';
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (reason) report.mutate({ targetType: type, targetId: id, clubId: type === 'USER' ? clubId : undefined, reason, detail: detail.trim() || undefined });
  };
  const fieldError = report.error instanceof ApiError ? report.error.fieldError('detail') : undefined;
  return (
    <Page title={`${TARGETS[type]} 신고`}>
      <form className="form-col" onSubmit={submit} noValidate>
        <div className="page-head">
          <h1>{`${TARGETS[type]} 신고`}</h1>
          <p>신고 사유를 골라 주세요. 신고한 사람은 상대에게 알려지지 않아요.</p>
        </div>
        <div className="report-reasons" role="radiogroup" aria-label="신고 사유">
          {REASON_CODES.map((r) => (
            <button key={r} className="radio-row" type="button" role="radio" aria-checked={reason === r} onClick={() => setReason(r)}>
              {REASONS[r]}
              {reason === r ? <Icon name="check" size={18} /> : null}
            </button>
          ))}
        </div>
        <label className="field">
          <span>{needsDetail ? '설명' : '설명 (선택)'}</span>
          <textarea
            className="input"
            placeholder="어떤 점이 문제인지 적어 주세요"
            value={detail}
            maxLength={500}
            aria-invalid={fieldError ? true : undefined}
            onChange={(e) => setDetail(e.target.value)}
          />
          {fieldError ? <p className="err" role="alert">{fieldError}</p> : <p className="hint">{`${[...detail].length} / 500자`}</p>}
        </label>
        {report.error && !fieldError ? <p className="err" role="alert">{messageOf(report.error)}</p> : null}
        <div className="actions">
          <button className="primary wide" type="submit" disabled={!reason || (needsDetail && !detail.trim()) || report.isPending}>
            신고하기
          </button>
        </div>
      </form>
    </Page>
  );
}
