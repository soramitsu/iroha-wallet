import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import KamonCrest from "@/components/KamonCrest.vue";
import { kamonFor, kamonPetalPath } from "@/design/kamon";
import vectors from "./fixtures/kamon-vectors.json";

describe("crests", () => {
  it.each(vectors)("draws $id the same on every platform", (vector) => {
    const { id, ...crest } = vector;
    expect(kamonFor(id)).toEqual(crest);
  });

  it("draws one closed petal per count and stays out of the way of screen readers", () => {
    const id = vectors[0].id;
    const wrapper = mount(KamonCrest, { props: { id } });
    const petals = wrapper.findAll("path.kamon-mark");
    expect(petals).toHaveLength(kamonFor(id).petals);
    expect(kamonPetalPath(kamonFor(id))).toMatch(/^M.*Z$/);
    expect(wrapper.attributes("aria-hidden")).toBe("true");
  });
});
