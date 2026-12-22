import { useNavigation, usePreventRemove } from 'expo-router';
import { useEffect, useState } from 'react';
import { confirm } from './kit';

/**
 * 쓰던 내용이 있으면 뒤로 갈 때 묻는다. 두 번째 단계의 뒤로(제스처 · Android 버튼)는 첫 단계로.
 * 돌려준 함수는 막기를 먼저 풀고 그다음 화면을 옮긴다. 막은 채로 옮기면 같은 이동이 끝없이 되돌아온다
 */
export function useConfirmLeave(active: boolean, toPrevStep?: () => void) {
  const navigation = useNavigation();
  const [move, setMove] = useState<{ go: () => void } | null>(null);
  const leave = (go: () => void) => setMove({ go });
  usePreventRemove(!move && (active || !!toPrevStep), ({ data }) => {
    const proceed = () => leave(() => navigation.dispatch(data.action));
    const kind = data.action.type;
    if (kind !== 'GO_BACK' && kind !== 'POP') {
      proceed();
    } else if (toPrevStep) {
      toPrevStep();
    } else {
      void confirm('작성한 내용이 사라져요', '나가면 저장되지 않아요.', '나가기').then((ok) => ok && proceed());
    }
  });
  // usePreventRemove보다 뒤에 있어야 막기가 풀린 다음에 돈다
  useEffect(() => move?.go(), [move]);
  return leave;
}
