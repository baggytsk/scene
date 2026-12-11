import { router } from 'expo-router';
import { ScrollView } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { canManage, useApplicants } from '../../../../club/api';
import { useManaged } from '../../../../club/manage';
import { Empty, ErrorText, Header, Loading, Row, Screen, Sub } from '../../../../ui/kit';

/** S-42 동아리 관리. 내 권한에 맞는 항목만 보인다 */
export default function Manage() {
  const { clubId, club, perms, owner } = useManaged();
  const members = perms.has('MEMBER_MANAGE');
  const applicants = useApplicants(clubId, members);
  const go = (path: string) => () => router.push(`/clubs/${clubId}/manage/${path}`);

  if (club.isPending) return <Loading />;
  const waiting = applicants.data?.items?.length ?? 0;

  return (
    <Screen>
      <Header title="동아리 관리" />
      <ErrorText>{club.error ? messageOf(club.error) : undefined}</ErrorText>
      {club.data && !canManage(club.data) ? <Empty>관리 권한이 없어요</Empty> : null}
      {club.data && canManage(club.data) ? (
        <ScrollView contentContainerStyle={{ gap: 4, paddingBottom: 24 }}>
          {members ? (
            <>
              <Sub>부원</Sub>
              <Row title="가입 신청" sub={waiting ? `대기 ${waiting}명` : '대기 없음'} onPress={go('applications')} />
              <Row title="부원 관리" sub="역할 지정 · 강퇴" onPress={go('members')} />
              <Row title="역할 · 권한" onPress={go('roles')} />
              <Row title="가입 설정" sub={club.data.joinPolicy === 'AUTO' ? '바로 가입' : '승인 필요'} onPress={go('join')} />
              <Row title="기록" sub="가입 · 역할" onPress={go('history')} />
            </>
          ) : null}
          {perms.has('CLUB_MANAGE') ? (
            <>
              <Sub>동아리 정보</Sub>
              <Row title="동아리 정보 수정" sub="소개 · 사진 · 모집 · 장르 · 지역" onPress={go('profile')} />
            </>
          ) : null}
          {owner ? (
            <>
              <Sub>소유자만</Sub>
              <Row title="소유자 넘기기" onPress={go('transfer')} />
              <Row title="동아리 삭제" onPress={go('delete')} />
            </>
          ) : null}
        </ScrollView>
      ) : null}
    </Screen>
  );
}
