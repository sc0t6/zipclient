<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import { open } from "@tauri-apps/plugin-dialog";
import ContentBrowser from "./ContentBrowser.vue";
import Dropdown from "./Dropdown.vue";
import Modal from "./Modal.vue";
import { api, errorText, type ContentVersion, type Datapack, type DatapackSource, type Instance, type SearchHit, type World } from "../api";
import { useNotify } from "../stores/notify";

const props = defineProps<{ instance: Instance }>();
const world = defineModel<string>("world", { default: "" });
const notify = useNotify();
const worlds = ref<World[]>([]);
const packs = ref<Datapack[]>([]);
const sources = ref<DatapackSource[]>([]);
const loaded = ref(false);
const removing = ref<Datapack | null>(null);
const mode = ref<"installed" | "browse">("installed");
const busy = reactive<Record<string, boolean>>({});

const options = computed(() => worlds.value.map((w) => ({ value: w.folder, label: w.name })));
const worldName = computed(() => worlds.value.find((w) => w.folder === world.value)?.name ?? world.value);
const byFile = computed(() => new Map(sources.value.map((s) => [s.file, s])));
const installed = computed(() => new Map(sources.value.map((s) => [s.projectId, { versionId: s.versionId, version: s.version }])));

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

async function install(hit: SearchHit, version: ContentVersion | null) {
  busy[hit.id] = true;
  try {
    const title = await api.installDatapack(props.instance.id, world.value, hit.source, hit.id, version?.id ?? null);
    notify.success("Datapack added", `${title} is in ${worldName.value}. It loads the next time you open the world.`);
    await loadPacks();
  } catch (e) {
    notify.error(`Could not add ${hit.title}`, errorText(e));
  } finally {
    busy[hit.id] = false;
  }
}

function subline(p: Datapack) {
  const version = byFile.value.get(p.name)?.version ?? "";
  return version && version !== p.name ? `${version} · ${p.name}` : p.name;
}

function size(p: Datapack) {
  if (p.folder) return "Folder";
  return p.size > 1048576 ? `${(p.size / 1048576).toFixed(1)} MB` : `${Math.max(1, Math.round(p.size / 1024))} KB`;
}

watch(world, loadPacks);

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

    <ContentBrowser v-else-if="worlds.length" kind="datapack" :minecraft="instance.minecraft" :installed="installed" :busy="busy" placeholder="Search datapacks.." @install="install">
      <template #back><button class="btn" @click="mode = 'installed'">‹ Installed</button></template>
      <template #filters>
        <span>· adds to</span>
        <Dropdown v-model="world" :options="options" class="pick small" />
      </template>
    </ContentBrowser>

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

.list {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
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

.empty {
  flex: 1;
  display: grid;
  place-items: center;
  color: var(--text-dim);
  font-size: calc(12px * var(--text-scale, 1));
}
</style>
