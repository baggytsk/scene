import { router, useIsFocused } from 'expo-router';
import { useState } from 'react';
import { signupDraft } from '../auth/signupDraft';
import { hasPage, useTerms } from '../auth/terms';
import { useConfirmLeave } from '../ui/leave';
import { ask } from '../web/dialog';
import { Icon } from '../web/Icon';
import { Out } from '../web/Go';
import { Page } from '../web/Page';
import { Failed, ListLoading } from '../web/parts';

/** 웹 약관 동의 (가입 1/3). 한 번에 동의는 필수만 켜고, 선택 알림은 따로 누른다. 전문 보기는 동의와 분리한다 */
export default function Terms() {
  const askLeave = useAskLeave();
  const terms = useTerms();
  const [checked, setChecked] = useState<Set<string>>(new Set());
  const [deadlineAlert, setDeadlineAlert] = useState(false);

  if (terms.isPending) {
    return (
      <Page title="약관 동의">
        <div className="form-col"><ListLoading what="약관을" count={3} /></div>
      </Page>
    );
  }
  if (terms.isError) {
    return (
      <Page title="약관 동의">
        <div className="form-col"><Failed error={terms.error} onRetry={() => void terms.refetch()} /></div>
      </Page>
    );
  }

  const items = terms.data;
  const required = items.filter((t) => t.required).map((t) => t.type);
  const requiredDone = required.every((t) => checked.has(t));
  const toggle = (code: string) =>
    setChecked((prev) => {
      const next = new Set(prev);
      if (next.has(code)) next.delete(code);
      else next.add(code);
      return next;
    });
  const next = () => {
    signupDraft.setAgreements(items.filter((t) => checked.has(t.type)).map((t) => ({ type: t.type, version: t.version })));
    signupDraft.setDeadlineAlert(deadlineAlert);
    router.push('/signup/profile');
  };

  const row = (label: string, sub: string | undefined, on: boolean, onToggle: () => void, view?: React.ReactNode) => (
    <div key={label} style={{ display: 'flex', alignItems: 'center' }}>
      <button className="check-row" type="button" role="checkbox" aria-checked={on} onClick={onToggle} style={{ flex: 1 }}>
        <span className="check-box">{on ? <Icon name="check" size={14} /> : null}</span>
        <span className="check-main">
          <b>{label}</b>
          {sub ? <span>{sub}</span> : null}
        </span>
      </button>
      {view}
    </div>
  );

  return (
    <Page title="약관 동의">
      <div className="form-col">
        <div className="auth-steps">
          <button className="textbtn" type="button" onClick={askLeave}>가입 그만두기</button>
          <span>1 / 3</span>
        </div>
        <div className="page-head">
          <h1>필수 약관에 동의해 주세요</h1>
        </div>
        <div className="consent-all">
          {row('필수 항목 모두 동의', undefined, requiredDone, () =>
            setChecked((prev) => new Set(requiredDone ? [...prev].filter((t) => !required.includes(t as (typeof required)[number])) : [...prev, ...required])),
          )}
        </div>
        <div className="consent-list">
          {items.map((t) =>
            row(
              `${t.title} (${t.required ? '필수' : '선택'})`,
              undefined,
              checked.has(t.type),
              () => toggle(t.type),
              hasPage(t.url) ? (
                <Out className="consent-view" href={t.url} aria-label={`${t.title} 전문 보기`}>
                  보기
                </Out>
              ) : undefined,
            ),
          )}
          {row('스크랩한 행사의 마감 알림 (선택)', '신청 마감 하루 전부터 한 번 알려 드려요. 나중에 알림 설정에서 바꿀 수 있어요', deadlineAlert, () => setDeadlineAlert(!deadlineAlert))}
        </div>
        <div className="actions">
          <button className="primary wide" type="button" disabled={!requiredDone} onClick={next}>
            다음
          </button>
        </div>
      </div>
    </Page>
  );
}

/** 가입 첫 화면에서 뒤로 가면 확인 뒤 가입 값을 지우고 로그인으로 */
function useAskLeave() {
  const askLeave = () =>
    void ask('가입을 그만둘까요?', '동의한 내용은 저장되지 않아요.', '그만두기').then((ok) => {
      if (ok) {
        leave(() => {
          signupDraft.clear();
          router.replace('/login');
        });
      }
    });
  const leave = useConfirmLeave(false, useIsFocused() ? askLeave : undefined);
  return askLeave;
}
