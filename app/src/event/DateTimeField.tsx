import { useState } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { dayLabel, label as timeText, monthOf, seoulDate, seoulHour, seoulMinute, toIso, todaySeoul } from '../reservation/seoul';
import { Button, ErrorText, Label, Sheet, Text } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';
import { MonthGrid, TimePicker } from './MonthGrid';

/** 누르면 달력 + 시각 시트. dateOnly면 날짜만 고르고 시각은 그대로 둔다 */
export function DateTimeField({ label, value, minDate, dateOnly, error, onChange }: { label: string; value: string; minDate?: string; dateOnly?: boolean; error?: string; onChange: (iso: string) => void }) {
  const [open, setOpen] = useState(false);
  const date = seoulDate(value);
  const hour = seoulHour(value);
  const minute = seoulMinute(value);
  const [month, setMonth] = useState(monthOf(date));
  const today = todaySeoul();
  const shown = dateOnly ? dayLabel(date) : timeText(value);
  return (
    <View style={{ gap: space.sm }}>
      <Label>{label}</Label>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={`${label} ${shown}`}
        onPress={() => {
          setMonth(monthOf(date));
          setOpen(true);
        }}
        style={{ height: size.field, borderRadius: radius.lg, backgroundColor: color.fill, paddingHorizontal: 18, justifyContent: 'center' }}
      >
        <Text style={type.body}>{shown}</Text>
      </Pressable>
      <ErrorText>{error}</ErrorText>
      {open ? (
        <Sheet title={`${label} · ${shown}`} onClose={() => setOpen(false)}>
          <ScrollView style={{ flexGrow: 0 }} contentContainerStyle={{ gap: space.lg }}>
            <MonthGrid month={month} selected={date} today={today} minDate={minDate ?? today} onMonth={setMonth} onSelect={(d) => onChange(toIso(d, hour, minute))} />
            {dateOnly ? null : <TimePicker hour={hour} minute={minute} onChange={(h, m) => onChange(toIso(date, h, m))} />}
          </ScrollView>
          <Button label="확인" onPress={() => setOpen(false)} />
        </Sheet>
      ) : null}
    </View>
  );
}
