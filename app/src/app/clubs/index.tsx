import { ClubFinder } from '../../club/ClubFinder';
import { Header, Screen } from '../../ui/kit';

/** S-30 동아리 찾기 */
export default function FindClubs() {
  return (
    <Screen>
      <ClubFinder header={<Header title="동아리 찾기" />} />
    </Screen>
  );
}
