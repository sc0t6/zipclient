<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import { open } from "@tauri-apps/plugin-dialog";
import { openUrl } from "@tauri-apps/plugin-opener";
import Dropdown from "./Dropdown.vue";
import Modal from "./Modal.vue";
import ModItem from "./ModItem.vue";
import ModDetails from "./ModDetails.vue";
import VirtualList from "./VirtualList.vue";
import type { MenuItem } from "./KebabMenu.vue";
import { api, errorText, formatCount, type ContentVersion, type Datapack, type DatapackSource, type Instance, type SearchHit, type World } from "../api";
import { useApp } from "../stores/app";
import { useNotify } from "../stores/notify";
import { useSettings } from "../stores/settings";

const props = defineProps<{ instance: Instance }>();
const world = defineModel<string>("world", { default: "" });
const app = useApp();
const notify = useNotify();
const settings = useSettings();
const worlds = ref<World[]>([]);
const packs = ref<Datapack[]>([]);
const sources = ref<DatapackSource[]>([]);
const loaded = ref(false);
const removing = ref<Datapack | null>(null);
const mode = ref<"installed" | "browse">("installed");

const query = ref("");
const category = ref("");
const sort = ref("relevance");
const source = ref(settings.ui.sources.modrinth || !app.info?.curseforgeConfigured ? "modrinth" : "curseforge");
const hits = ref<SearchHit[]>([]);
const total = ref(0);
const searching = ref(false);
const categories = ref<{ id: string; name: string }[]>([]);
const busy = reactive<Record<string, boolean>>({});
const chosen = reactive<Record<string, ContentVersion>>({});
const versionFor = ref<SearchHit | null>(null);
const versionList = ref<ContentVersion[]>([]);
const versionLoading = ref(false);
const detail = ref<SearchHit | null>(null);
let searchTimer = 0;
let searchToken = 0;

const options = computed(() => worlds.value.map((w) => ({ value: w.folder, label: w.name })));
const worldName = computed(() => worlds.value.find((w) => w.folder === world.value)?.name ?? world.value);
const byFile = computed(() => new Map(sources.value.map((s) => [s.file, s])));
const byProject = computed(() => new Map(sources.value.map((s) => [s.projectId, s])));
const rowHeight = computed(() => (settings.ui.mods.compact ? 64 : 84));
const sourceOptions = computed(() => [
  ...(settings.ui.sources.modrinth ? [{ value: "modrinth", label: "Modrinth" }] : []),
  ...(settings.ui.sources.curseforge ? [{ value: "curseforge", label: "CurseForge", disabled: !app.info?.curseforgeConfigured, hint: app.info?.curseforgeConfigured ? "" : "Unavailable" }] : []),
]);
const sortOptions = [
  { value: "relevance", label: "Relevance" },
  { value: "downloads", label: "Downloads" },
  { value: "updated", label: "Updated" },
  { value: "newest", label: "Newest" },
];
const categoryOptions = computed(() => [{ value: "", label: "All categories" }, ...categories.value.map((c) => ({ value: c.id, label: c.name }))]);

watch(
  sourceOptions,
  (list) => {
    if (!list.some((o) => o.value === source.value)) source.value = list[0]?.value ?? "modrinth";
  },
  { immediate: true },
);

async function loadPacks() {
  if (!world.value) return;
  try {
    [packs.value, sources.value] = await Promise.all([api.datapacks(props.instance.id, world.value), api.datapackSources(props.instance.id, world.value)]);
  } catch (e) {
    notify.error("Could not read datapacks", errorText(e));
  }
}

async function importPacks() {
  const paths = await open({ multiple: true, filters: [{ name: "Datapack", extensions: ["zip"] }] });
  if (!paths) return;
  try {
    const added = await api.importDatapacks(props.instance.id, world.value, Array.isArray(paths) ? paths : [paths]);
    notify.success(`${added} datapack${added === 1 ? "" : "s"} added`, "They load the next time you open the world.");
  } catch (e) {
    notify.error("Could not add datapack", errorText(e));
  }
  loadPacks();
}

async function remove() {
  const p = removing.value;
  removing.value = null;
  if (!p) return;
  try {
    await api.removeDatapack(props.instance.id, world.value, p.name);
  } catch (e) {
    notify.error("Could not remove datapack", errorText(e));
  }
  loadPacks();
}

function subline(p: Datapack) {
  const version = byFile.value.get(p.name)?.version ?? "";
  return version && version !== p.name ? `${version} · ${p.name}` : p.name;
}

function size(p: Datapack) {
  if (p.folder) return "Folder";
  return p.size > 1048576 ? `${(p.size / 1048576).toFixed(1)} MB` : `${Math.max(1, Math.round(p.size / 1024))} KB`;
}

async function search(reset = true) {
  const token = ++searchToken;
  searching.value = true;
  try {
    const result = await api.search({
      source: source.value,
      kind: "datapack",
      query: query.value,
      minecraft: props.instance.minecraft,
      loader: props.instance.loader,
      category: category.value,
      sort: sort.value,
      offset: reset ? 0 : hits.value.length,
      limit: 20,
    });
    if (token !== searchToken) return;
    hits.value = reset ? result.hits : [...hits.value, ...result.hits.filter((h) => !hits.value.some((x) => x.id === h.id))];
    total.value = result.total;
  } catch (e) {
    if (token === searchToken) notify.error("Search failed", errorText(e));
  } finally {
    if (token === searchToken) searching.value = false;
  }
}

function more() {
  if (!searching.value && hits.value.length < total.value) search(false);
}

async function loadCategories() {
  try {
    categories.value = await api.categories(source.value, "datapack");
  } catch {
    categories.value = [];
  }
  if (!categories.value.some((c) => c.id === category.value)) category.value = "";
}

async function install(hit: SearchHit) {
  busy[hit.id] = true;
  try {
    const title = await api.installDatapack(props.instance.id, world.value, hit.source, hit.id, chosen[hit.id]?.id ?? null);
    delete chosen[hit.id];
    notify.success("Datapack added", `${title} is in ${worldName.value}. It loads the next time you open the world.`);
    await loadPacks();
  } catch (e) {
    notify.error(`Could not add ${hit.title}`, errorText(e));
  } finally {
    busy[hit.id] = false;
  }
}

async function chooseVersion(hit: SearchHit) {
  versionFor.value = hit;
  versionList.value = [];
  versionLoading.value = true;
  try {
    versionList.value = await api.contentVersions(hit.source, hit.id, "datapack", props.instance.minecraft, props.instance.loader);
  } catch (e) {
    notify.error("Could not load versions", errorText(e));
  } finally {
    versionLoading.value = false;
  }
}

function pickVersion(v: ContentVersion) {
  if (versionFor.value) chosen[versionFor.value.id] = v;
  versionFor.value = null;
}

function isInstalled(hit: SearchHit) {
  const s = byProject.value.get(hit.id);
  return !!s && (!chosen[hit.id] || chosen[hit.id].id === s.versionId);
}

function versionLabel(hit: SearchHit) {
  if (chosen[hit.id]) return `v${chosen[hit.id].versionNumber}`;
  const s = byProject.value.get(hit.id);
  return s ? `✓ ${s.version || "Ver"}` : "+ Ver";
}

function installLabel(hit: SearchHit) {
  return byProject.value.has(hit.id) ? "Switch" : "+ Add";
}

function projectUrl(hit: SearchHit) {
  return hit.source === "curseforge" ? `https://www.curseforge.com/minecraft/data-packs/${hit.slug}` : `https://modrinth.com/datapack/${hit.slug}`;
}

function hitMenu(hit: SearchHit): MenuItem[] {
  return [
    { label: "Open page", run: () => openUrl(projectUrl(hit)) },
    { label: "Copy link", run: () => navigator.clipboard.writeText(projectUrl(hit)).catch(() => {}) },
  ];
}

watch(world, loadPacks);

watch([query, category, sort, source], () => {
  window.clearTimeout(searchTimer);
  searchTimer = window.setTimeout(() => search(true), 300);
});

watch(source, loadCategories);

watch(mode, (m) => {
  if (m === "browse" && !hits.value.length) {
    search(true);
    loadCategories();
  }
});

onMounted(async () => {
  try {
    worlds.value = await api.worlds(props.instance.id);
  } catch (e) {
    notify.error("Could not read worlds", errorText(e));
  }
  if (!worlds.value.some((w) => w.folder === world.value)) world.value = worlds.value[0]?.folder ?? "";
  await loadPacks();
  loaded.value = true;
});
</script>

<template>
  <div class="pane">
    <template v-if="worlds.length && mode === 'installed'">
      <div class="toolbar">
        <Dropdown v-model="world" :options="options" class="pick" />
        <span class="muted grow">{{ packs.length }} datapack{{ packs.length === 1 ? "" : "s" }}</span>
        <button class="btn primary" @click="mode = 'browse'">+ Browse</button>
        <button class="btn" @click="importPacks">Add file</button>
        <button class="btn ghost" @click="api.openInstanceFolder(instance.id, `saves/${world}/datapacks`)">Folder</button>
      </div>
      <div v-if="packs.length" class="scroll list">
        <div v-for="p in packs" :key="p.name" class="pack">
          <div v-if="byFile.get(p.name)" class="icon">
            <img v-if="byFile.get(p.name)!.iconUrl" :src="byFile.get(p.name)!.iconUrl" loading="lazy" alt="" />
            <span v-else>{{ byFile.get(p.name)!.title.charAt(0).toUpperCase() }}</span>
          </div>
          <span v-else class="kind">{{ p.folder ? "DIR" : "ZIP" }}</span>
          <div class="grow text">
            <div class="ellipsis name">{{ byFile.get(p.name)?.title || p.name.replace(/\.zip$/i, "") }}</div>
            <div v-if="byFile.get(p.name)" class="ellipsis sub">{{ subline(p) }}</div>
          </div>
          <span v-if="byFile.get(p.name)" class="src" :class="byFile.get(p.name)!.source">{{ byFile.get(p.name)!.source }}</span>
          <span class="muted">{{ size(p) }}</span>
          <button class="btn ghost danger-text" @click="removing = p">Remove</button>
        </div>
      </div>
      <div v-else-if="loaded" class="empty">This world has no datapacks. Browse Modrinth and CurseForge, or add a .zip.</div>
    </template>

    <template v-else-if="worlds.length">
      <div class="toolbar">
        <button class="btn" @click="mode = 'installed'">‹ Installed</button>
        <input v-model="query" class="field pill grow" placeholder="Search datapacks.." />
        <Dropdown v-model="category" :options="categoryOptions" class="w140" searchable />
        <Dropdown v-model="sort" :options="sortOptions" class="w110" />
        <Dropdown v-model="source" :options="sourceOptions" class="w120" />
      </div>
      <div class="filters">
        <span>Minecraft {{ instance.minecraft }} · {{ formatCount(total) }} found · adds to</span>
        <Dropdown v-model="world" :options="options" class="pick small" />
      </div>
      <VirtualList v-if="hits.length" class="results" :items="hits" :item-height="rowHeight" :gap="6" :key-of="(h) => h.id" @end="more">
        <template #default="{ item }">
          <ModItem
            :icon="item.iconUrl"
            :title="item.title"
            :subtitle="item.author ? `by ${item.author}` : ''"
            :description="settings.ui.mods.descriptions ? item.description : ''"
            :compact="settings.ui.mods.compact"
            :chips="[...(item.downloads ? [`↓ ${formatCount(item.downloads)}`] : []), ...(chosen[item.id] ? [`Ver ${chosen[item.id].versionNumber}`] : []), ...item.categories.slice(0, 3)]"
            :install-label="installLabel(item)"
            :busy="busy[item.id]"
            :installed="isInstalled(item)"
            :version-label="versionLabel(item)"
            :version-done="!chosen[item.id] && byProject.has(item.id)"
            :menu="hitMenu(item)"
            @install="install(item)"
            @version="chooseVersion(item)"
            @open="detail = item"
            @more="detail = item"
            @all="detail = item"
          />
        </template>
        <template #footer>
          <div v-if="searching" class="empty"><span class="spinner" /></div>
        </template>
      </VirtualList>
      <div v-else-if="searching" class="empty"><span class="spinner" /></div>
      <div v-else class="empty">No datapacks found for Minecraft {{ instance.minecraft }}.</div>
    </template>

    <div v-else-if="loaded" class="empty">Datapacks live inside worlds. Create a world in game first.</div>

    <Modal v-if="removing" title="Remove datapack?" :width="420" @close="removing = null">
      <div class="confirm">
        <p><b>{{ removing.name }}</b> will be deleted from this world. Anything it added stays in the world, but its recipes and functions stop working.</p>
        <div class="row end">
          <button class="btn" @click="removing = null">Cancel</button>
          <button class="btn danger" @click="remove">Remove</button>
        </div>
      </div>
    </Modal>

    <Modal v-if="versionFor" :title="versionFor.title" :width="520" @close="versionFor = null">
      <div class="versions scroll">
        <button v-for="v in versionList" :key="v.id" class="version" :class="{ on: chosen[versionFor.id]?.id === v.id }" @click="pickVersion(v)">
          <div class="grow">
            <div class="ellipsis"><b>{{ v.versionNumber }}</b> <span class="muted">{{ v.name !== v.versionNumber ? v.name : "" }}</span></div>
            <div class="vsub ellipsis">{{ v.gameVersions.slice(0, 6).join(", ") }}{{ v.gameVersions.length > 6 ? "…" : "" }}</div>
          </div>
          <span v-if="byProject.get(versionFor.id)?.versionId === v.id" class="tag ok">Installed</span>
          <span v-else-if="chosen[versionFor.id]?.id === v.id" class="tag">Selected</span>
          <span v-if="v.channel !== 'release'" class="src">{{ v.channel }}</span>
          <span class="vdate">{{ v.date.slice(0, 10) }}</span>
        </button>
        <div v-if="versionLoading" class="empty"><span class="spinner" /></div>
        <div v-else-if="!versionList.length" class="empty">No datapack versions for Minecraft {{ instance.minecraft }}.</div>
      </div>
    </Modal>

    <ModDetails
      v-if="detail"
      :key="detail.source + detail.id"
      :source="detail.source"
      :project-id="detail.id"
      :title="detail.title"
      :icon-url="detail.iconUrl"
      :author="detail.author"
      :summary="detail.description"
      :page-url="projectUrl(detail)"
      :action="{ label: installLabel(detail), busy: busy[detail.id], disabled: false, done: isInstalled(detail) }"
      @action="detail && install(detail)"
      @close="detail = null"
    />
  </div>
</template>

<style scoped>
.pane {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 14px 12px;
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: calc(12px * var(--text-scale, 1));
}

.pick {
  width: 240px;
}

.pick.small {
  width: 200px;
}

.w140 {
  width: 140px;
}

.w110 {
  width: 110px;
}

.w120 {
  width: 120px;
}

.filters {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: calc(11px * var(--text-scale, 1));
  color: var(--text-faint);
}

.list {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.results {
  flex: 1;
  min-height: 0;
  padding-top: 3px;
}

.pack {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 8px 6px 10px;
  border-radius: var(--r-small);
  background: var(--panel-2);
  border: 1px solid transparent;
  font-size: calc(12px * var(--text-scale, 1));
}

.pack:hover {
  border-color: var(--border-soft);
}

.kind {
  font-size: calc(9px * var(--text-scale, 1));
  font-weight: 700;
  letter-spacing: 0.06em;
  padding: 2px 6px;
  border-radius: 4px;
  background: var(--panel-3);
  color: var(--text-faint);
}

.icon {
  width: 30px;
  height: 30px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 6px;
  overflow: hidden;
  background: var(--panel-3);
  color: var(--text-dim);
  font-weight: 700;
}

.icon img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.text {
  min-width: 0;
}

.name {
  font-weight: 500;
}

.sub {
  font-size: calc(10px * var(--text-scale, 1));
  color: var(--text-dim);
  margin-top: 1px;
}

.src {
  font-size: calc(9px * var(--text-scale, 1));
  text-transform: uppercase;
  letter-spacing: 0.05em;
  padding: 2px 6px;
  border-radius: 10px;
  background: var(--panel-3);
  color: var(--text-faint);
  flex: none;
}

.src.modrinth {
  color: #5fd38d;
}

.src.curseforge {
  color: #f0884d;
}

.danger-text {
  color: var(--danger-text);
}

.confirm {
  padding: 0 16px 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.versions {
  padding: 0 16px 16px;
  max-height: 60vh;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.version {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  text-align: left;
  border-radius: var(--r-row);
  background: var(--panel);
  font-size: calc(12px * var(--text-scale, 1));
  transition: background var(--t-fast);
}

.version:hover {
  background: var(--chip-hover);
}

.version.on {
  background: var(--accent-bg-hover);
}

.vsub {
  font-size: calc(10px * var(--text-scale, 1));
  color: var(--text-dim);
  margin-top: 2px;
}

.tag {
  font-size: calc(10px * var(--text-scale, 1));
  padding: 2px 7px;
  border-radius: 10px;
  background: var(--panel-3);
  color: var(--text-dim);
  flex: none;
}

.tag.ok {
  color: var(--accent);
  background: var(--accent-bg);
}

.vdate {
  font-size: calc(10px * var(--text-scale, 1));
  color: var(--text-faint);
  flex: none;
}

.empty {
  flex: 1;
  display: grid;
  place-items: center;
  color: var(--text-dim);
  font-size: calc(12px * var(--text-scale, 1));
}
</style>
