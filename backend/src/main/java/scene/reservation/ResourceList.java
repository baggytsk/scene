package scene.reservation;

import java.util.List;

/** 공간 목록 (이름순) */
public record ResourceList(List<ResourceView> items) {
}
