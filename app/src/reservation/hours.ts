/** 공간의 예약 가능 시간 (서울). 0~24는 제한 없음, 끝이 시작보다 이르면 다음 날까지. 앞 서버는 두 값을 주지 않는다 */
type Open = { openHour?: number; closeHour?: number };

const pad = (h: number) => `${String(h).padStart(2, '0')}:00`;

function openAt({ openHour = 0, closeHour = 24 }: Open, hour: number): boolean {
  return closeHour > openHour ? hour >= openHour && hour < closeHour : hour >= openHour || hour < closeHour;
}

/** 이 시각부터 이어서 쓸 수 있는 시간. 닫힌 시각이면 0 */
export function openRun(open: Open, hour: number): number {
  let n = 0;
  while (n < 24 && openAt(open, (hour + n) % 24)) n++;
  return n;
}

export function closeText(openHour: number, closeHour: number): string {
  return closeHour < openHour ? `다음 날 ${pad(closeHour)}` : pad(closeHour);
}

/** '09:00–22:00' · '18:00–다음 날 02:00'. 제한이 없으면 undefined */
export function openText({ openHour = 0, closeHour = 24 }: Open): string | undefined {
  return openHour === 0 && closeHour === 24 ? undefined : `${pad(openHour)}–${closeText(openHour, closeHour)}`;
}
