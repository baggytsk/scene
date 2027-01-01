import { useState } from 'react';
import { signOut } from '../auth/signOut';
import { Button, Sheet, afterSheet } from '../ui/kit';

/** 로그아웃을 묻는 시트와 여는 함수. 나가는 중에는 다시 열지 않는다 */
export function useLogout() {
  const [asking, setAsking] = useState(false);
  const [busy, setBusy] = useState(false);
  const sheet = asking ? (
    <Sheet title="로그아웃할까요?" message="다시 로그인하면 신청과 동아리 활동을 이어서 볼 수 있어요." onClose={() => setAsking(false)}>
      <Button
        label="로그아웃하기"
        onPress={() => {
          setAsking(false);
          setBusy(true);
          afterSheet(() => void signOut());
        }}
      />
      <Button variant="plain" label="계속 이용하기" onPress={() => setAsking(false)} />
    </Sheet>
  ) : null;
  return { sheet, ask: () => !busy && setAsking(true) };
}
