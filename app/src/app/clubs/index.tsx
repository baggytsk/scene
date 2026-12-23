import { useLocalSearchParams } from 'expo-router';
import { ClubFinder } from '../../club/ClubFinder';
import { Header, Screen } from '../../ui/kit';

/** S-30 동아리 찾기. 전체 검색의 '더 보기'는 검색어를 들고 온다 */
export default function FindClubs() {
  const { q } = useLocalSearchParams<{ q?: string }>();
  return (
    <Screen>
      <ClubFinder initial={q} header={<Header title="동아리 찾기" />} />
    </Screen>
  );
}
