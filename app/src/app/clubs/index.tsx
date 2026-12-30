import { useLocalSearchParams } from 'expo-router';
import { ClubFinder } from '../../club/ClubFinder';
import { Screen } from '../../ui/kit';

/** S-30 동아리 찾기. 전체 검색의 '더 보기'와 동아리 탭은 검색어를 들고 온다 */
export default function FindClubs() {
  const { q } = useLocalSearchParams<{ q?: string }>();
  return (
    <Screen full>
      <ClubFinder initial={q} />
    </Screen>
  );
}
