import { describe, expect, it } from "vitest";
import {
  closingHeight,
  referendumTextProblem,
  startHeightOptions,
  votingLengthOptions,
} from "@/utils/referendumSchedule";
import type { LedgerClock, ReferendumCreation } from "@/types/parliament";

const clock: LedgerClock = {
  current_height: "22560",
  current_block_timestamp_ms: "1766620800000",
  target_block_time_ms: "1000",
};
const creation: ReferendumCreation = {
  available: true,
  refusal: null,
  active_referendum_id: null,
  earliest_start_height: "22611",
  latest_start_height: "26161",
  minimum_window_blocks: "50",
  maximum_window_blocks: "3600",
  title_max_bytes: 160,
  question_max_bytes: 2000,
};

describe("referendum schedule", () => {
  it("offers readable lengths inside the network limits", () => {
    expect(votingLengthOptions(creation, clock)).toEqual([600n, 1800n, 3600n]);
    expect(
      votingLengthOptions(
        { ...creation, minimum_window_blocks: "3600" },
        clock,
      ),
    ).toEqual([3600n]);
  });

  it("leaves time to sign before the earliest start", () => {
    expect(startHeightOptions(creation, clock)).toEqual([22911n, 26160n]);
  });

  it("stays inside a range shorter than the signing margin", () => {
    const [soonest, ...later] = startHeightOptions(
      { ...creation, latest_start_height: "22631" },
      clock,
    );
    expect(soonest).toBe(22621n);
    expect(later).toEqual([]);
  });

  it("counts both ends of the voting window", () => {
    expect(closingHeight(22911n, 3600n)).toBe(26510n);
  });

  it("applies the ledger rules for text", () => {
    expect(referendumTextProblem("", 160, false)).toBe("empty");
    expect(referendumTextProblem("é".repeat(81), 160, false)).toBe("too_long");
    expect(referendumTextProblem("one\ntwo", 160, false)).toBe("characters");
    expect(referendumTextProblem("one\ntwo", 160, true)).toBeNull();
    expect(referendumTextProblem("a\u202eb", 160, true)).toBe("characters");
    expect(referendumTextProblem("a\u2028b", 160, true)).toBe("characters");
    expect(referendumTextProblem("a\u200db", 160, false)).toBeNull();
    expect(referendumTextProblem("Keep the lights on?", 160, false)).toBeNull();
  });
});
