import type { ReactNode } from 'react';
import { View } from 'react-native';
import { ClubShell, type ClubSection } from '../club/ClubShell';
import { color } from './tokens';
import { WideProvider } from './wide';

const CLUB = 'clubs/[clubId]/';
/** 가입 신청은 동아리 밖 화면이라 서브 사이드바를 붙이지 않는다 (미리보기도: 이름이 'index') */
const OUTSIDE = ['index', 'apply', 'application'];

/** 'clubs/[clubId]/' 뒤의 화면 이름 → 메뉴 */
function sectionOf(name: string): ClubSection {
  const [first, second] = name.split('/');
  // 연습실 예약 아래에 있지만 운영진만 쓰는 화면
  if (first === 'reservations' && ['requests', 'returns', 'recurring', 'spaces'].includes(second)) return 'manage';
  if (first === 'member') return 'members';
  if (first === 'me') return 'activity';
  return first === 'reservations' || first === 'board' || first === 'members' || first === 'activity' || first === 'items' || first === 'manage' ? first : 'home';
}

/**
 * 루트 Stack의 화면마다 씌우는 웹 틀. 동아리 내부 화면이면 서브 사이드바와 넓은 본문을 붙인다.
 * 폴더 _layout으로 묶으면 앱에서도 화면이 쌓이지 않아 뒤로 가기와 목록 상태가 사라진다
 */
export function ScreenFrame({ name, params, children }: { name: string; params?: object; children: ReactNode }) {
  const clubId = (params as { clubId?: string } | undefined)?.clubId;
  const inside = name.startsWith(CLUB) ? name.slice(CLUB.length) : '';
  return (
    <View style={{ flex: 1, backgroundColor: color.bg }}>
      {clubId && inside && !OUTSIDE.includes(inside) ? (
        <ClubShell clubId={clubId} active={sectionOf(inside)}>
          <WideProvider>{children}</WideProvider>
        </ClubShell>
      ) : (
        children
      )}
    </View>
  );
}
