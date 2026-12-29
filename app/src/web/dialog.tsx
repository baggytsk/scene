import { useEffect, useId, useLayoutEffect, useRef, useState, type ReactNode } from 'react';

/** 창. 브라우저의 dialog라 Tab이 창 안에서 돌고, Esc로 닫히고, 닫으면 누른 버튼으로 돌아간다 */
export function Dialog({ title, message, stack, onClose, children }: { title: string; message?: string; /** 버튼을 위아래로 */ stack?: boolean; onClose: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null);
  const id = useId();
  useLayoutEffect(() => {
    const dialog = ref.current;
    dialog?.showModal();
    // 지워지기 전에 닫아야 브라우저가 포커스를 돌려놓는다
    return () => dialog?.close();
  }, []);
  return (
    <dialog
      ref={ref}
      className="sw dialog"
      aria-modal="true"
      aria-labelledby={`${id}-title`}
      aria-describedby={message ? `${id}-message` : undefined}
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      onClick={(e) => e.target === ref.current && onClose()}
    >
      <div className="dialog-in">
        <h2 id={`${id}-title`}>{title}</h2>
        {message ? <p id={`${id}-message`}>{message}</p> : null}
        <div className={stack ? 'dialog-actions stack' : 'dialog-actions'}>{children}</div>
      </div>
    </dialog>
  );
}

type Question = { title: string; message: string; ok: string; danger: boolean; answer: (ok: boolean) => void };
let openQuestion: ((q: Question) => void) | undefined;
let openToast: ((message: string) => void) | undefined;

/** 웹 화면의 확인 창 (앱 kit의 confirm과 같은 차례, 빨강은 지우기에만) */
export function ask(title: string, message: string, ok = '확인', tone: 'danger' | 'primary' = 'primary'): Promise<boolean> {
  return new Promise((answer) => (openQuestion ? openQuestion({ title, message, ok, danger: tone === 'danger', answer }) : answer(false)));
}

/** 잠깐 보이는 한 줄. 화면 낭독기도 읽는다 */
export function toast(message: string) {
  openToast?.(message);
}

/** 루트에 하나만 둔다 (Frame.web.tsx) */
export function DialogHost() {
  const [question, setQuestion] = useState<Question | null>(null);
  const [message, setMessage] = useState<{ text: string; seq: number } | null>(null);
  useEffect(() => {
    openQuestion = (q) =>
      setQuestion((now) => {
        now?.answer(false);
        return q;
      });
    openToast = (text) => setMessage((now) => ({ text, seq: (now?.seq ?? 0) + 1 }));
    return () => {
      openQuestion = undefined;
      openToast = undefined;
    };
  }, []);
  useEffect(() => {
    if (!message) return;
    const timer = setTimeout(() => setMessage(null), 4000);
    return () => clearTimeout(timer);
  }, [message]);
  const close = (ok: boolean) => {
    question?.answer(ok);
    setQuestion(null);
  };
  return (
    <>
      {question ? (
        <Dialog title={question.title} message={question.message} onClose={() => close(false)}>
          <button className="secondary" type="button" onClick={() => close(false)}>
            돌아가기
          </button>
          <button className={question.danger ? 'dangerbtn' : 'primary'} type="button" onClick={() => close(true)}>
            {question.ok}
          </button>
        </Dialog>
      ) : null}
      <div className="sw toast-area" role="status" aria-live="polite" aria-atomic="true">
        {message ? (
          <span key={message.seq} className="toast">
            {message.text}
          </span>
        ) : null}
      </div>
    </>
  );
}
