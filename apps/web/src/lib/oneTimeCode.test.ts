import { describe, expect, it } from "vitest";
import { codeDigits, nextCode } from "./oneTimeCode";

describe("codeDigits", () => {
  it("keeps only digits, at most six", () => {
    expect(codeDigits("123 456")).toBe("123456");
    expect(codeDigits("12-34-56 789")).toBe("123456");
    expect(codeDigits("abc")).toBe("");
  });
});

describe("nextCode", () => {
  it("adds a typed digit and takes one off on delete", () => {
    expect(nextCode("12", "123")).toBe("123");
    expect(nextCode("123", "12")).toBe("12");
    expect(nextCode("12", "12a")).toBe("12");
  });

  it("spreads a pasted code over all six wherever it lands", () => {
    expect(nextCode("", "123456")).toBe("123456");
    // In a middle box, after three typed digits.
    expect(nextCode("987", "987654321")).toBe("654321");
    expect(nextCode("", "123 456")).toBe("123456");
    expect(nextCode("98", "98123 456")).toBe("123456");
    // A password manager that replaces the whole field.
    expect(nextCode("13", "246810")).toBe("246810");
  });

  it("goes on from the typed digits after a short paste", () => {
    expect(nextCode("12", "1234")).toBe("1234");
    expect(nextCode("1234", "1234567")).toBe("123456");
  });
});
