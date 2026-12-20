const businessDateFormatter = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Ho_Chi_Minh',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
});

export function businessDateISO(date: Date = new Date()): string {
  return businessDateFormatter.format(date);
}
