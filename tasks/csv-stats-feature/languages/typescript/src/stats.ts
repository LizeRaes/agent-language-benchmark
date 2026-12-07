export class CsvStats {
  constructor(private readonly values: number[]) {}

  count(): number {
    this.require();
    return this.values.length;
  }

  min(): number {
    this.require();
    return Math.min(...this.values);
  }

  max(): number {
    this.require();
    return Math.max(...this.values);
  }

  mean(): number {
    this.require();
    return this.values.reduce((a, b) => a + b, 0) / this.values.length;
  }

  median(): number {
    throw new Error("implement median");
  }

  sampleStdev(): number {
    throw new Error("implement sampleStdev");
  }

  private require(): void {
    if (this.values.length === 0) {
      throw new Error("empty column");
    }
  }
}
