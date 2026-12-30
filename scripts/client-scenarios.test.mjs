import test from "node:test";
import assert from "node:assert/strict";
import { scenarios, verifyClientLog } from "./client-scenarios.mjs";
import { readFileSync } from "node:fs";

const mods = ["sodium", "iris", "immediatelyfast", "exordium"];
const minecraftVersion = readFileSync(new URL("../gradle.properties", import.meta.url), "utf8")
    .match(/^minecraft_version\s*=\s*(\S+)\s*$/m)[1];
const verify = (scenario, log) => verifyClientLog(scenario, log, minecraftVersion);
// Optional native cursor integrations must load their real dependency set.

test("Reese's optional profile carries Sodium and uses the pinned mod ID", () => {
    const available = [...mods, "reeses-sodium-options"];
    const single = scenarios(["reeses"], available);
    assert.deepEqual(single[0].required, ["sodium", "reeses-sodium-options"]);
    const all = scenarios(["all"], available);
    assert.equal(all.filter(s => s.profile === "reeses").length, 1);
    assert.ok(all.find(s => s.profile === "combined").required.includes("reeses-sodium-options"));
    assert.throws(() => scenarios(["reeses"], ["reeses-sodium-options"]));
});
test("Sodium Extra runs with its required Sodium dependency and joins the combined profile", () => {
    const available = [...mods, "sodium-extra"];
    assert.deepEqual(scenarios(["sodiumextra"], available)[0].required, ["sodium", "sodium-extra"]);
    assert.deepEqual(scenarios(["sodium"], available)[0].required, ["sodium"]);
    assert.equal(scenarios(["all"], available).filter(s => s.profile === "sodiumextra").length, 1);
    assert.deepEqual(scenarios(["combined"], available)[0].required, available);
    assert.throws(() => scenarios(["sodiumextra"], ["sodium-extra"]), /Expected/);
});

test("renderer reloads run separately and require a single complete pixel-verification marker", () => {
    const scenario = scenarios(["rendererreload"], mods)[0];
    assert.deepEqual(scenario.required, []);
    const marker = "Renderer resource reload client checks passed: 100 actual reloads, raw glyphs, MSDF, snapshot replay and blur pixels";
    assert.equal(verify(scenario, marker), 1);
    assert.throws(() => verify(scenario, marker.replace("100 actual", "99 actual")), /100 actual/);
    assert.throws(() => verify(scenario, marker + "\n" + marker), /100 actual/);
    assert.throws(() => verify(scenario, "BUILD SUCCESSFUL"), /100 actual/);
});

test("all uses separate runs and never replaces the normal base test with the soak", () => {
    const plan = scenarios(["all", "--offline", "--soak"], mods);
    assert.deepEqual(plan.map(c => c.id), ["full", "rendererreload", "base", "exordium", "sodium", "iris", "immediatelyfast", "combined", "base-soak"]);
    assert.equal(plan.at(-1).cycles, 100);
    assert.deepEqual(plan.at(-2).required, mods);
    assert.equal(scenarios(["all"], mods).length, 8);
    assert.equal(scenarios(["base", "--soak"], mods).length, 1);
    assert.deepEqual(scenarios(["combined", "--soak"], mods),
        [{ id: "combined-soak", profile: "combined", required: mods, cycles: 100 }]);
    for (const args of [[], ["other"], ["toString"], ["full", "--soak"], ["rendererreload", "--soak"], ["base", "--typo"]]) {
        assert.throws(() => scenarios(args, mods), /Expected/);
    }
});

test("a fresh but incomplete log or a longer mod prefix cannot pass", () => {
    const [scenario] = scenarios(["sodium"], mods);
    const output = ["Verified optional mods: sodium", "Port runtime mixin call sites verified, sodium=true, iris=false",
        "Verified resource reload 1/1", "Phaze " + minecraftVersion + " port smoke PASSED"].map(s => "[STDOUT]: " + s).join("\r\n");
    assert.equal(verify(scenario, output), 4);
    assert.throws(() => verify(scenario, output.replace("sodium", "sodium,iris")), /optional mods/);
    assert.throws(() => verify(scenario, output.replace("1/1", "1/100")), /ordered/);
    assert.throws(() => verify(scenarios(["full"], mods)[0], output), /Cosmetics menu replay/);
    assert.throws(() => verify(scenarios(["exordium"], mods)[0], output.replace("sodium", "exordium")), /main buffer/);
    assert.throws(() => verifyClientLog(scenario, output), /target Minecraft/);
    assert.throws(() => verifyClientLog(scenario, output, "0.0"), /Missing Phaze 0.0/);
});

test("check every reload, including missing or duplicate intermediate steps", () => {
    const [scenario] = scenarios(["base", "--soak"], mods);
    const output = ["Verified optional mods: base", "Port runtime mixin call sites verified",
        ...Array.from({ length: 100 }, (_, i) => "Verified resource reload " + (i + 1) + "/100"),
        "Phaze " + minecraftVersion + " port smoke PASSED"].join("\n");
    assert.equal(verify(scenario, output), 103);
    assert.throws(() => verify(scenario, output.replace("51/100", "50/100")), /ordered/);
    assert.throws(() => verify(scenario, output.replace("Verified resource reload 13/100", "")), /ordered/);
});

test("an unpublished optional mod is excluded from all and rejected as an explicit profile", () => {
    const available = mods.filter(mod => mod !== "exordium");
    const plan = scenarios(["all"], available);
    assert.deepEqual(plan.map(s => s.id), ["full", "rendererreload", "base", "sodium", "iris", "immediatelyfast", "combined"]);
    assert.deepEqual(plan.at(-1).required, available);
    assert.throws(() => scenarios(["exordium"], available), /Expected/);
});
