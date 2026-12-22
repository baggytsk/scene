import { Directory, File, Paths } from 'expo-file-system';
import * as Sharing from 'expo-sharing';
import { Platform } from 'react-native';
import { api } from '../api/client';
import { isWeb } from '../auth/tokens';
import { unwrap } from '../club/api';
import { todaySeoul } from '../reservation/seoul';

/** 내려받은 명단(실명 · 연락처)을 두는 캐시 폴더 */
const folder = () => new Directory(Paths.cache, 'roster-exports');

/**
 * 남은 명단 파일을 지운다. 공유 시트가 닫힌 직후에는 받는 앱이 아직 읽는 중일 수 있어,
 * 다음 내보내기 때와 앱을 켤 때 지운다
 */
export function clearExports() {
  if (isWeb) return;
  try {
    const dir = folder();
    if (dir.exists) dir.delete();
  } catch (e) {
    console.warn('명단 파일을 지우지 못했어요', e);
  }
}

/** 명단 CSV: 앱은 공유 시트, 웹은 내려받기. 부를 때마다 서버에 내보내기 기록이 남으므로 스스로 다시 부르지 않는다 */
export async function exportRoster(eventId: string): Promise<void> {
  const body = await unwrap(
    api.POST('/events/{eventId}/applications/exports', { params: { path: { eventId } }, parseAs: 'arrayBuffer' }),
  );
  const bytes = new Uint8Array(body as unknown as ArrayBuffer);
  // 서버의 파일 이름 규칙 (CORS가 Content-Disposition을 열지 않아 웹은 못 읽는다)
  const name = `scene-applicants-${eventId.slice(0, 8)}-${todaySeoul().replaceAll('-', '')}.csv`;
  if (isWeb) {
    const url = URL.createObjectURL(new Blob([bytes], { type: 'text/csv;charset=utf-8' }));
    const link = document.createElement('a');
    link.href = url;
    link.download = name;
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 10_000);
    return;
  }
  clearExports();
  const dir = folder();
  dir.create({ intermediates: true, idempotent: true });
  const file = new File(dir, name);
  file.create({ overwrite: true });
  file.write(bytes);
  // iOS는 파일 이름의 확장자로 안다. 종류를 함께 주면 확장자가 한 번 더 붙을 수 있다
  await Sharing.shareAsync(file.uri, Platform.OS === 'android' ? { mimeType: 'text/csv' } : undefined);
}
