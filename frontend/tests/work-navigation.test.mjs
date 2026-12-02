import assert from "node:assert/strict";
import test from "node:test";
import {
  canonicalWorks,
  getWorkKind,
  getUnitUrl,
  getWorkUrl,
  normalizeSearch,
  slugifyTitle,
} from "../src/features/catalog/workNavigation.js";

test("gera destinos canônicos distintos para anime e leitura com o mesmo título", () => {
  assert.equal(
    getWorkUrl({ id: 151807, kind: "anime", title: "Solo Leveling" }),
    "/animes/solo-leveling-151807",
  );
  assert.equal(
    getWorkUrl({ id: 105398, kind: "manhwa", title: "Solo Leveling" }),
    "/leituras/solo-leveling-105398",
  );
  assert.notEqual(
    canonicalWorks.soloLevelingAnime,
    canonicalWorks.soloLevelingReading,
  );
});

test("normaliza acentos e não inventa destino sem identidade", () => {
  assert.equal(slugifyTitle("Coração de Dragão!"), "coracao-de-dragao");
  assert.equal(normalizeSearch("  CORAÇÃO!! "), "coracao");
  assert.equal(getWorkUrl({ kind: "anime", title: "Sem ID" }), null);
  assert.equal(
    getWorkUrl({ id: 1, kind: "desconhecido", title: "Sem tipo" }),
    null,
  );
});

test("mediaFamily é o contrato principal e manhua/OEL continuam como leitura", () => {
  assert.equal(getWorkKind({ mediaFamily: "ANIMATION", kind: "desconhecido" }), "anime");
  assert.equal(getWorkKind({ mediaFamily: "READING", kind: "desconhecido" }), "reading");
  assert.equal(getWorkKind({ kind: "manhua" }), "reading");
  assert.equal(getWorkKind({ kind: "OEL" }), "reading");
});

test("unidades só abrem experiências realmente cadastradas", () => {
  // ID da obra + número não é identidade de episódio/capítulo.
  assert.equal(getUnitUrl({ id: 151807, kind: "anime" }, 2), null);
  assert.equal(getUnitUrl({ id: 105398, kind: "manhwa" }, 173), null);
  assert.equal(getUnitUrl({ id: 9, kind: "anime" }, 2), null);
  assert.equal(
    getUnitUrl({ mediaFamily: "ANIMATION" }, { id: "episode-id" }),
    "/player?episode=episode-id",
  );
  assert.equal(
    getUnitUrl({ mediaFamily: "READING" }, { id: "chapter-id", editionId: "edition-id" }),
    "/leitor?chapter=chapter-id&edition=edition-id",
  );
});
