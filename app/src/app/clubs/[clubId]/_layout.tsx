import { Slot, useLocalSearchParams, usePathname } from 'expo-router';
import { ClubShell } from '../../../club/ClubShell';
import { WideProvider } from '../../../ui/wide';

/** 미리보기와 가입 신청은 동아리 밖 화면이라 서브 사이드바를 붙이지 않는다 */
const OUTSIDE = ['', 'apply', 'application'];

/** 동아리 내부 화면 틀. 앱에서는 ClubShell이 그대로 통과하고, 웹에서는 서브 사이드바와 넓은 본문이 붙는다 */
export default function ClubLayout() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const path = usePathname();
  const rest = path.startsWith(`/clubs/${clubId}`) ? path.slice(clubId.length + 7).replace(/^\//, '') : '';
  if (!clubId || OUTSIDE.includes(rest)) return <Slot />;
  return (
    <ClubShell clubId={clubId}>
      <WideProvider>
        <Slot />
      </WideProvider>
    </ClubShell>
  );
}
