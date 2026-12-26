import { ApiError, messageOf } from '../api/errors';
import { notify } from '../ui/kit';
import { ReasonScreen } from '../ui/ReasonScreen';
import { useRejectReservation } from './api';

const REASONS = ['동아리 행사', '점검, 공사', '시간 조정 필요'];

/** 예약 · 물품 대여 거절 (사유는 신청자에게 전달). 상세 화면이 자기 대신 그린다 */
export function RejectScreen({ clubId, reservationId, onClose, onStale }: {
  clubId: string;
  reservationId: string;
  onClose: () => void;
  /** 그사이 다른 사람이 처리했다: 상세를 다시 읽는다 */
  onStale: () => void;
}) {
  const reject = useRejectReservation(clubId);
  return (
    <ReasonScreen
      heading="신청 거절"
      title="거절 사유를 골라주세요"
      sub="사유 없이 거절해도 돼요."
      reasons={REASONS}
      placeholder="신청자에게 남길 말을 적어주세요"
      hint="신청자에게 전달돼요. 90일 뒤 지워져요."
      optional
      maxLength={200}
      submitLabel="거절하기"
      busy={reject.isPending}
      onBack={onClose}
      onSubmit={(reason, leave) =>
        reject.mutate(
          { reservationId, reason: reason || undefined },
          {
            onSuccess: () => leave(onClose),
            onError: (e) => {
              notify('거절하지 못했어요', messageOf(e));
              if (e instanceof ApiError && e.problem.status === 409) {
                onStale();
                leave(onClose);
              }
            },
          },
        )
      }
    />
  );
}
