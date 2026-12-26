import { View } from 'react-native';
import { Note, Section, SwitchRow } from '../ui/kit';
import { MEMBER_PERMISSIONS, OPERATION_PERMISSIONS, PERMISSIONS, type Permission } from './codes';

const HINTS: Record<Permission, string> = {
  POST_WRITE: '게시판 글, 댓글',
  RESERVATION_CREATE: '연습 공간, 물품',
  NOTICE_MANAGE: '공지 등록, 고정, 다른 사람의 공지 지우기',
  POST_MANAGE: '다른 사람의 글과 댓글 지우기. 공지에 달린 댓글도 지울 수 있어요',
  RESERVATION_APPROVE: '승인, 거절, 시간 차단, 반납',
  RESOURCE_MANAGE: '연습실 등록, 수정, 사용 규칙',
  ITEM_MANAGE: '등록, 고치기, 지우기. 대여 승인은 예약 승인 권한이에요',
  MEMBER_MANAGE: '가입 승인, 내보내기, 역할, 실명 보기',
  CLUB_MANAGE: '동아리 정보, 동아리 행사',
};

/**
 * 권한 고르기 (역할 고치기 · 매니저가 함께 쓴다). 부원 권한과 운영 권한을 나눠 보인다.
 * shown: 보일 권한. 나머지는 이 화면에서 줄 수 없는 것이다
 */
export function PermissionSwitches({ shown, value, onChange }: { shown: readonly Permission[]; value: readonly Permission[]; onChange: (next: Permission[]) => void }) {
  const toggle = (p: Permission) => onChange(value.includes(p) ? value.filter((x) => x !== p) : [...value, p]);
  const group = (title: string, codes: readonly Permission[]) => {
    const list = codes.filter((p) => shown.includes(p));
    return list.length ? (
      <View>
        <Section title={title} />
        {list.map((p) => (
          <SwitchRow key={p} label={PERMISSIONS[p]} sub={HINTS[p]} value={value.includes(p)} onChange={() => toggle(p)} />
        ))}
      </View>
    ) : null;
  };
  return (
    <>
      {group('부원 권한', MEMBER_PERMISSIONS)}
      {!value.length ? <Note>권한이 없으면 보기만 할 수 있어요.</Note> : !value.includes('RESERVATION_CREATE') ? <Note>예약하기를 끄면 시간표를 보기만 해요.</Note> : null}
      {group('운영 권한', OPERATION_PERMISSIONS)}
    </>
  );
}
