import test from "node:test";
import assert from "node:assert/strict";
import worker, { normalizeCode, sha256Hex } from "../src/index.js";

test("normalizes activation codes", () => {
  assert.equal(
    normalizeCode("jump-23456-abcde-fghjk-mnpqr"),
    "JUMP-23456-ABCDE-FGHJK-MNPQR"
  );
  assert.equal(normalizeCode("bad-code"), "");
});

test("sha256 is stable", async () => {
  assert.equal((await sha256Hex("test")).length, 64);
  assert.equal(await sha256Hex("test"), await sha256Hex("test"));
});

class FakeDb {
  constructor(rows) {
    this.rows = rows;
  }

  prepare(sql) {
    const db = this;
    return {
      bind(...values) {
        return {
          async first() {
            if (sql.startsWith("UPDATE activation_codes")) {
              const [device, receipt, activatedAt, lastSeenAt, appVersion, hash] = values;
              const row = db.rows.get(hash);
              if (!row || row.disabled || row.device_hash !== null) return null;
              Object.assign(row, {
                device_hash: device,
                receipt,
                activated_at: activatedAt,
                last_seen_at: lastSeenAt,
                app_version: appVersion,
              });
              return { serial: row.serial, receipt, activated_at: activatedAt };
            }
            if (sql.startsWith("SELECT serial")) {
              return db.rows.get(values[0]) || null;
            }
            throw new Error(`Unexpected first SQL: ${sql}`);
          },
          async run() {
            const [lastSeenAt, appVersion, hash] = values;
            const row = db.rows.get(hash);
            if (row) Object.assign(row, { last_seen_at: lastSeenAt, app_version: appVersion });
            return { success: true };
          },
        };
      },
    };
  }
}

async function activationRequest(code, device) {
  return new Request("https://example.test/v1/activate", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({
      code,
      device_id: device,
      product_id: "wechat-jump-mobile",
      app_version: "1.10.0",
      version_code: 13,
    }),
  });
}

test("claims once, restores on the same device, and rejects another device", async () => {
  const pepper = "p".repeat(64);
  const code = "JUMP-23456-ABCDE-FGHJK-MNPQR";
  const hash = await sha256Hex(`${pepper}:${code}`);
  const rows = new Map([[hash, {
    serial: 1,
    device_hash: null,
    receipt: null,
    activated_at: null,
    disabled: 0,
  }]]);
  const env = {
    CODE_PEPPER: pepper,
    PRODUCT_ID: "wechat-jump-mobile",
    MIN_APP_VERSION_CODE: "13",
    DB: new FakeDb(rows),
  };
  const deviceA = "a".repeat(64);
  const deviceB = "b".repeat(64);

  let response = await worker.fetch(await activationRequest(code, deviceA), env);
  let body = await response.json();
  assert.equal(response.status, 200);
  assert.equal(body.status, "activated");
  assert.ok(body.receipt.length >= 32);

  response = await worker.fetch(await activationRequest(code, deviceA), env);
  body = await response.json();
  assert.equal(response.status, 200);
  assert.equal(body.status, "already_activated");

  response = await worker.fetch(await activationRequest(code, deviceB), env);
  body = await response.json();
  assert.equal(response.status, 409);
  assert.equal(body.error, "code_used");
});
