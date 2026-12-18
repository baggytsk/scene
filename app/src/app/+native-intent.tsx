import { appPathFromLink } from '../share/links';

/**
 * 앱이 받은 주소를 화면 주소로 바꾼다 (네이티브만, 웹은 이 파일을 쓰지 않는다).
 * 공유 링크 /e · /c는 서버 주소이고 앱 화면은 /events · /clubs라서 여기서 잇는다.
 * 여기서 예외가 나면 앱 시작이 깨지므로 appPathFromLink는 던지지 않는다.
 */
export function redirectSystemPath({ path }: { path: string; initial: boolean }) {
  return appPathFromLink(path);
}
