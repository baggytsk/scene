import { useEffect, useState, type FormEvent } from 'react';
import { ApiError, messageOf } from '../api/errors';
import { AdminGate } from '../web/AdminGate';
import { Icon } from '../web/Icon';
import type { ServiceNotice } from './api';

type Draft = { title: string; body: string; important: boolean };

/**
 * 웹 공지 쓰기 · 고치기. 앱 NoticeForm과 같은 차례: 새 공지는 미리보기 뒤에 올리고,
 * 고칠 때는 중요를 바꾸지 못하고 미리보기 없이 저장한다.
 * onSubmit은 저장한 뒤 화면을 옮길 함수를 돌려준다. 실패하면 던진다 (쓴 내용은 남는다)
 */
export function NoticeForm({ notice, onSubmit }: { notice?: ServiceNotice; onSubmit: (draft: Draft) => Promise<() => void> }) {
  const [draft, setDraft] = useState<Draft>({ title: notice?.title ?? '', body: notice?.body ?? '', important: false });
  const [errors, setErrors] = useState<{ title?: string; body?: string; form?: string }>({});
  const [dirty, setDirty] = useState(false);
  const [preview, setPreview] = useState(false);
  const [busy, setBusy] = useState(false);
  const heading = notice ? '공지 수정' : '서비스 공지 쓰기';

  // 쓰던 글을 새로고침 · 탭 닫기로 잃지 않게
  useEffect(() => {
    if (!dirty) return;
    const warn = (e: BeforeUnloadEvent) => e.preventDefault();
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [dirty]);

  const set = (change: Partial<Draft>) => {
    setDirty(true);
    setDraft((d) => ({ ...d, ...change }));
    setErrors({});
  };
  const save = async () => {
    setBusy(true);
    setErrors({});
    try {
      const go = await onSubmit({ ...draft, title: draft.title.trim(), body: draft.body.trim() });
      setDirty(false);
      go();
    } catch (e) {
      const title = e instanceof ApiError ? e.fieldError('title') : undefined;
      const body = e instanceof ApiError ? e.fieldError('body') : undefined;
      setErrors({ title, body, form: title || body ? undefined : messageOf(e) });
      if (title || body) setPreview(false);
    } finally {
      setBusy(false);
    }
  };
  const next = (e: FormEvent) => {
    e.preventDefault();
    const title = draft.title.trim() ? undefined : '제목을 적어 주세요';
    const body = draft.body.trim() ? undefined : '본문을 적어 주세요';
    if (title || body) setErrors({ title, body });
    else if (notice) void save();
    else setPreview(true);
  };

  return (
    <AdminGate title={preview ? '공지 미리보기' : heading} current="/admin/notices/new">
      {preview ? (
        <div className="form-col" style={{ margin: 0 }}>
          {draft.important ? (
            <p style={{ marginBottom: 12 }}>
              <span className="badge dark">중요</span>
            </p>
          ) : null}
          <h2 style={{ fontSize: 24, marginBottom: 16 }}>{draft.title.trim()}</h2>
          <div className="prose" style={{ lineHeight: 1.7 }}>
            {draft.body.trim()}
          </div>
          <p className="notice">
            {draft.important
              ? '회원 모두에게 알림이 가고, 올린 뒤에는 고칠 수 없어요. 틀리면 내리고 새로 올려야 해요.'
              : '알림 없이 전체 공지에만 올라가요. 꼭 알려야 하면 돌아가서 중요 공지를 켜 주세요.'}
          </p>
          {errors.form ? (
            <p className="err" role="alert">
              {errors.form}
            </p>
          ) : null}
          <div className="actions">
            <button className="secondary" type="button" disabled={busy} onClick={() => setPreview(false)}>
              돌아가서 고치기
            </button>
            <button className="primary" type="button" disabled={busy} onClick={() => void save()}>
              {busy ? '올리는 중' : '공지 올리기'}
            </button>
          </div>
        </div>
      ) : (
        <form className="form-col" style={{ margin: 0 }} onSubmit={next} noValidate>
          <label className="field">
            <span>제목</span>
            <input
              className="input"
              value={draft.title}
              onChange={(e) => set({ title: e.target.value })}
              maxLength={100}
              aria-invalid={!!errors.title || undefined}
              aria-describedby={errors.title ? 'notice-title-err' : undefined}
            />
            {errors.title ? (
              <span className="err" id="notice-title-err" role="alert">
                {errors.title}
              </span>
            ) : null}
          </label>
          <label className="field">
            <span>본문</span>
            <textarea
              className="input"
              value={draft.body}
              onChange={(e) => set({ body: e.target.value })}
              maxLength={5000}
              rows={12}
              aria-invalid={!!errors.body || undefined}
              aria-describedby={errors.body ? 'notice-body-err' : undefined}
            />
            {errors.body ? (
              <span className="err" id="notice-body-err" role="alert">
                {errors.body}
              </span>
            ) : null}
          </label>
          {notice ? (
            <p className="hint">고친 시각이 함께 보이고, 알림은 다시 가지 않아요.</p>
          ) : (
            <div className="menu-list">
              <div className="menu-row">
                <span className="menu-main">
                  <b>중요 공지</b>
                  <span>회원 모두에게 알림. 약관, 처리방침이 바뀌면 꼭 켜 주세요</span>
                </span>
                <button
                  className="switch"
                  type="button"
                  role="switch"
                  aria-checked={draft.important}
                  aria-label="중요 공지"
                  onClick={() => set({ important: !draft.important })}
                />
              </div>
            </div>
          )}
          {errors.form ? (
            <p className="err" role="alert">
              {errors.form}
            </p>
          ) : null}
          <div className="actions">
            <button className="primary" type="submit" disabled={busy}>
              {busy ? '저장하는 중' : notice ? '저장하기' : '미리 보기'}
              {notice ? null : <Icon name="next" size={16} />}
            </button>
          </div>
        </form>
      )}
    </AdminGate>
  );
}
