package scene.reservation;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * 예약 한 건 + 공간 이름 (지운 공간이어도 이름이 나온다).
 *
 * @param returnRecord 사용 후 기록. 담당자 본인 · 예약 승인 권한자에게만 싣는다 (다른 부원에게는 있어도 비어 있다)
 * @param returnWritable 지금 내가 기록을 남기거나 고칠 수 있는가
 * @param overlaps 승인 대기를 예약 승인 권한자가 볼 때만: 같은 시간의 다른 대기 (이 신청을 승인하면 거절된다)
 */
public record ReservationDetail(ReservationView reservation, String resourceName,
        @Nullable ReturnRecord returnRecord, boolean returnWritable, List<ReservationView> overlaps) {
}
