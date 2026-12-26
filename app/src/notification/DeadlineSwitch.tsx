import { messageOf } from '../api/errors';
import { ErrorText, SwitchRow } from '../ui/kit';
import { useChooseNotification, useNotificationSettings } from './api';
import { enableOnDevice } from './push';

/** 스크랩한 행사의 마감 알림. 알림 설정과 스크랩한 행사 화면에 있다. 설정을 못 읽으면 보이지 않는다 */
export function DeadlineSwitch({ faint }: { faint?: boolean }) {
  const settings = useNotificationSettings();
  const choose = useChooseNotification();
  const on = settings.data?.items.find((i) => i.category === 'SCRAP_DEADLINE')?.enabled;
  if (on === undefined) return null;
  return (
    <>
      <SwitchRow
        label="스크랩한 행사의 마감 알림"
        sub="신청 마감 하루 전부터 한 번 알려 드려요"
        faint={faint}
        value={choose.isPending ? choose.variables.enabled : on}
        onChange={(enabled) => {
          choose.mutate({ category: 'SCRAP_DEADLINE', enabled });
          // 폰 권한이 없으면 여기서 묻는다. 거절해도 알림함에는 온다
          if (enabled) void enableOnDevice();
        }}
      />
      <ErrorText>{choose.isError ? messageOf(choose.error) : undefined}</ErrorText>
    </>
  );
}
