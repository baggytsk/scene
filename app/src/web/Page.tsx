import { useFocusEffect } from 'expo-router';
import { useCallback, useRef, type ReactNode } from 'react';
import { CONTACT_EMAIL } from '../contact';
import { useTerms } from '../auth/terms';

/** 지금 보이는 화면의 본문으로 포커스를 옮긴다 (건너뛰기 링크 · 화면 이동 뒤) */
export function focusMain() {
  const mains = [...document.querySelectorAll<HTMLElement>('main.main')];
  mains.findLast((m) => m.offsetParent !== null)?.focus({ preventScroll: true });
}

let moved = false;

/** 웹 화면 하나: 스크롤되는 본문 + 푸터. 뒤로 오면 떠날 때 누른 곳으로 포커스가 돌아온다 */
export function Page({ title, children }: { title: string; children: ReactNode }) {
  const main = useRef<HTMLElement>(null);
  const left = useRef<HTMLElement | null>(null);
  useFocusEffect(
    useCallback(() => {
      document.title = `${title} | SCENE`;
      return () => {
        document.title = 'SCENE';
      };
    }, [title]),
  );
  useFocusEffect(
    useCallback(() => {
      const page = main.current;
      // 처음 연 화면은 그대로 둔다 (첫 Tab이 건너뛰기 링크여야 한다)
      if (moved) (left.current?.isConnected ? left.current : page)?.focus({ preventScroll: true });
      moved = true;
      const remember = (e: FocusEvent) => {
        left.current = e.target as HTMLElement;
      };
      page?.addEventListener('focusin', remember);
      return () => page?.removeEventListener('focusin', remember);
    }, []),
  );
  return (
    <div className="sw page">
      <main ref={main} className="main wrap" tabIndex={-1}>
        {children}
      </main>
      <Footer />
    </div>
  );
}

const mail = (subject: string) => `mailto:${CONTACT_EMAIL}?subject=${encodeURIComponent(subject)}`;

export function Footer() {
  const terms = useTerms();
  // 전문 주소는 절대 주소일 수도, 같은 도메인 경로(/terms/…)일 수도 있다
  const page = (word: string) => terms.data?.find((t) => (/^https?:\/\//.test(t.url) || t.url.startsWith('/terms/')) && t.title.includes(word));
  const service = page('이용약관');
  const privacy = page('개인정보');
  return (
    <footer className="footer">
      <div className="wrap footer-in">
        <span className="logo">SCENE.</span>
        <nav className="footer-links" aria-label="약관과 문의">
          {service ? (
            <a href={service.url} target="_blank" rel="noopener">
              이용약관
            </a>
          ) : null}
          {privacy ? (
            <a href={privacy.url} target="_blank" rel="noopener">
              개인정보 처리방침
            </a>
          ) : null}
          <a href={mail('SCENE 행사 삭제 요청')}>행사 삭제 요청</a>
          <a href={mail('SCENE 문의')}>문의하기</a>
        </nav>
        <p className="footer-tagline">대학 스트릿댄스 행사와 동아리를 한곳에서</p>
      </div>
    </footer>
  );
}

export const removalMail = (title: string) => mail(`SCENE 포스터 삭제 요청: ${title}`);
export const correctionMail = (title: string) => mail(`SCENE 행사 수정 요청: ${title}`);
