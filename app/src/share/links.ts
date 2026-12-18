/**
 * 공유 링크 → 앱 화면 주소. 링크 모양은 서버가 정한다(응답의 shareUrl, 서버 ShareLinks).
 *   https://link.thescene.co.kr/e/{id} (유니버설 링크 · 앱 링크) · scene://e/{id} (공유 페이지의 '앱에서 열기') → /events/{id}
 *   …/c/{id} → /clubs/{id}
 * 들어오는 값은 경로 · 전체 주소 · 앱 주소 어느 것이든 올 수 있어(Expo 문서) 문자열로만 본다. 모르는 모양은 그대로 돌려준다.
 */
const UUID = '[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}';
const SHARE_PATH = new RegExp(`^(e|c)/(${UUID})(?:[/?#]|$)`);

export function appPathFromLink(path: string): string {
  try {
    let rest = path.trim();
    if (/^https?:\/\//i.test(rest)) {
      // 웹 주소: 호스트까지 뗀다
      rest = rest.replace(/^https?:\/\/[^/?#]*/i, '');
    } else {
      // 앱 주소(scene://e/…): 주소 이름만 뗀다 — 'e'가 호스트 자리에 온다
      rest = rest.replace(/^[a-z][a-z0-9+.-]*:\/\//i, '');
    }
    const match = SHARE_PATH.exec(rest.replace(/^\/+/, ''));
    if (!match) {
      return path;
    }
    return `${match[1] === 'e' ? '/events' : '/clubs'}/${match[2].toLowerCase()}`;
  } catch {
    return path;
  }
}
