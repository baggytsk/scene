import { useQueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useState } from 'react';
import { failed, reached, useConnection } from '../api/connection';
import { API_URL } from '../config';
import { clockLabel } from '../reservation/seoul';

/**
 * 웹 연결 끊김 배너. 요청 실패로 아는 상태(api/connection)에 브라우저 online/offline 신호를 더한다.
 * 끊긴 동안 이미 읽은 내용은 그대로 두고, 다시 이어지면 보고 있는 것을 다시 읽는다
 */
export function OfflineBanner() {
  const { lost, lastAt } = useConnection();
  const client = useQueryClient();
  const [busy, setBusy] = useState(false);
  // 브라우저가 오프라인이라고 해도 요청이 닿으면 이어진 것이다. 신호는 배너를 띄우는 쪽으로만 쓴다
  const [browserOff, setBrowserOff] = useState(false);

  const retry = useCallback(async () => {
    setBusy(true);
    try {
      await fetch(`${API_URL}/app/minimum-version`);
      reached();
      setBrowserOff(false);
      void client.invalidateQueries();
    } catch (e) {
      failed(e);
      setBrowserOff(true);
    } finally {
      setBusy(false);
    }
  }, [client]);

  useEffect(() => {
    const off = () => setBrowserOff(true);
    const on = () => void retry();
    if (!navigator.onLine) setBrowserOff(true);
    window.addEventListener('offline', off);
    window.addEventListener('online', on);
    return () => {
      window.removeEventListener('offline', off);
      window.removeEventListener('online', on);
    };
  }, [retry]);

  if (!lost && !browserOff) return null;
  return (
    <div className="sw" style={{ background: 'var(--bg)', paddingTop: 12 }}>
      <div className="wrap">
        <div className="offline-bar" role="alert" style={{ marginBottom: 12 }}>
          <span>
            <b>연결이 끊겼어요.</b> {lastAt ? `${clockLabel(new Date(lastAt).toISOString())} 기준 내용을 보여줘요.` : '마지막으로 확인한 내용을 보여줘요.'}
          </span>
          <button className="secondary" type="button" disabled={busy} onClick={() => void retry()}>
            {busy ? '연결하는 중' : '다시 연결하기'}
          </button>
        </div>
      </div>
    </div>
  );
}
