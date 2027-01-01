export function areStringSetsEqual(a: string[], b: string[]): boolean {
  const setA = Array.from(new Set(a)).sort();
  const setB = Array.from(new Set(b)).sort();
  if (setA.length !== setB.length) return false;
  for (let i = 0; i < setA.length; i += 1) {
    if (setA[i] !== setB[i]) return false;
  }
  return true;
}
