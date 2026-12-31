import { router } from 'expo-router';
import { useState } from 'react';
import { messageOf } from '../api/errors';
import { CONTACT_EMAIL } from '../contact';
import { REASONS, suspendedUntil } from '../report/labels';
import { Go } from '../web/Go';
import { Icon } from '../web/Icon';
import { Page } from '../web/Page';
import type { Me } from './session';
import { signOut } from './signOut';

/** 웹에서 이용이 정지된 회원에게 탭 대신 보이는 화면. 문의 · 공지 · 로그아웃 · 탈퇴만 할 수 있다 (앱과 같은 범위) */
export function Suspended({ suspension }: { suspension: Me['suspension'] }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();
  const leave = async () => {
    setBusy(true);
    setError(undefined);
    try {
      await signOut();
    } catch (e) {
      setError(messageOf(e));
    } finally {
      setBusy(false);
    }
  };
  return (
    <Page title="이용 정지">
      <div className="narrow">
        <div className="page-head">
          <h1>이용이 정지된 계정이에요</h1>
          <p>신고를 확인한 결과 이용약관을 어긴 것으로 판단했어요.</p>
        </div>
        <dl className="kvs">
          <div className="kv">
            <dt>사유</dt>
            <dd>{suspension ? REASONS[suspension.reason] : '확인할 수 없어요'}</dd>
          </div>
          <div className="kv">
            <dt>기간</dt>
            <dd>{suspension ? suspendedUntil(suspension.endsAt) : '확인할 수 없어요'}</dd>
          </div>
        </dl>
        <p className="notice">
          정지된 동안에는 문의하기, 서비스 공지 보기, 로그아웃, 회원 탈퇴만 할 수 있어요. 동아리와 행사 화면은 열리지 않아요.
          {suspension?.endsAt ? ' 기간이 끝나면 저절로 풀려요.' : ''} 이의가 있으면 {CONTACT_EMAIL}으로 알려 주세요.
        </p>
        <div className="menu-list" style={{ marginTop: 24 }}>
          <Go className="menu-row" href="/notifications?tab=notice">
            <Icon name="megaphone" size={20} />
            <span className="menu-main">
              <b>서비스 공지</b>
            </span>
            <Icon name="next" size={16} />
          </Go>
        </div>
        {error ? (
          <p className="err" role="alert">
            {error}
          </p>
        ) : null}
        <div className="actions">
          <a className="primary" href={`mailto:${CONTACT_EMAIL}?subject=${encodeURIComponent('이용 정지 문의')}`}>
            문의하기
          </a>
          <button className="secondary" type="button" disabled={busy} onClick={() => void leave()}>
            {busy ? '로그아웃하는 중' : '로그아웃'}
          </button>
          <button className="secondary" type="button" onClick={() => router.push('/me/withdraw')}>
            회원 탈퇴
          </button>
        </div>
      </div>
    </Page>
  );
}
