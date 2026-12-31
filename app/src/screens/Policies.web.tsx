import { useTerms } from '../auth/terms';
import { ProfileShell } from '../me/ProfileShell';
import { Go } from '../web/Go';
import { Icon } from '../web/Icon';
import { Page } from '../web/Page';
import { Empty, Failed, ListLoading } from '../web/parts';

/** 전문 주소인가. 서버가 같은 도메인 경로만 줄 수도 있다 (baseUrl 비움) */
const hasPage = (url: string) => /^https?:\/\//.test(url) || url.startsWith('/terms/');

/** 웹 약관과 정책. 전문은 서버가 준 주소에서 새 창으로 연다 */
export default function Policies() {
  const terms = useTerms();
  const items = terms.data?.filter((t) => hasPage(t.url)) ?? [];
  return (
    <ProfileShell>
    <Page title="약관과 정책">
      <div className="narrow">
        <div className="page-head">
          <h1>약관과 정책</h1>
          <p>전문을 눌러 확인할 수 있어요. 버전은 지금 동의받는 약관 버전이에요.</p>
        </div>
        {terms.isPending ? (
          <ListLoading what="약관을" count={3} />
        ) : terms.isError ? (
          <Failed error={terms.error} onRetry={() => void terms.refetch()} />
        ) : items.length ? (
          <div className="menu-list">
            {items.map((t) => (
              <a key={t.type} className="menu-row" href={t.url} target="_blank" rel="noopener noreferrer">
                <Icon name={t.type === 'PRIVACY_POLICY' ? 'lock' : 'post'} size={20} />
                <span className="menu-main">
                  <b>{t.title}</b>
                  <span>{`버전 ${t.version}${t.required ? ', 필수' : ''}`}</span>
                </span>
                <span className="menu-side">
                  전문 보기
                  <Icon name="external" size={16} />
                </span>
              </a>
            ))}
          </div>
        ) : (
          <Empty icon="post" title="아직 올라온 약관이 없어요" />
        )}
        <p className="hint" style={{ marginTop: 24 }}>
          궁금한 점은 <Go href="/notifications?tab=notice">전체 공지</Go>에서 먼저 확인해 주세요.
        </p>
      </div>
    </Page>
    </ProfileShell>
  );
}
