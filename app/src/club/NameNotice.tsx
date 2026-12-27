import { ErrorText, Note, useDebounced } from '../ui/kit';
import { useNameCheck } from './api';
import { REGIONS } from './codes';

/** 이름 칸 아래: 같은 학교에 있으면 막힌다고, 다른 곳에 있으면 알려만 준다. 확인하지 못했으면 아무 말도 하지 않는다 */
export function useNameNotice(name: string, schoolId?: string, exceptClubId?: string) {
  const settled = useDebounced(name.trim());
  const query = useNameCheck(settled, schoolId, exceptClubId);
  const check = query.data;
  /** 아직 확인하는 중. 확인하지 못했으면(오류) 막지 않고 저장할 때 서버가 본다 */
  const checking = name.trim().length >= 2 && (settled !== name.trim() || query.isLoading);
  if (!check || settled !== name.trim()) return { checking, taken: false, notice: null };
  if (check.taken) return { checking, taken: true, notice: <ErrorText>이 학교에 같은 이름이 있어요</ErrorText> };
  const similar = check.similar.map((c) => `${c.name} (${c.schoolName ?? REGIONS[c.region]})`).join(', ');
  return { checking, taken: false, notice: similar ? <Note>{`같은 이름의 동아리가 있어요: ${similar}`}</Note> : exceptClubId ? null : <Note>사용할 수 있는 이름이에요.</Note> };
}
