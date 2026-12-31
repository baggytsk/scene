import { useFocusEffect } from 'expo-router';
import { useCallback } from 'react';

/** 보이는 화면들의 제목. 화면 위에 다른 화면(고르기 창 등)이 떴다 닫히면 앞 제목으로 돌아간다 */
const shown: { title: string }[] = [];
const paint = () => {
  const top = shown.at(-1);
  document.title = top ? `${top.title} | SCENE` : 'SCENE';
};

/** 이 화면이 보이는 동안의 브라우저 탭 제목 */
export function useTabTitle(title: string) {
  useFocusEffect(
    useCallback(() => {
      const mine = { title };
      shown.push(mine);
      paint();
      return () => {
        shown.splice(shown.indexOf(mine), 1);
        paint();
      };
    }, [title]),
  );
}
