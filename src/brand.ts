import vanilla from "./assets/loaders/vanilla.svg";
import fabric from "./assets/loaders/fabric.svg";
import forge from "./assets/loaders/forge.svg";
import neoforge from "./assets/loaders/neoforge.svg";
import quilt from "./assets/loaders/quilt.svg";
import liteloader from "./assets/loaders/liteloader.svg";
import horizon from "./assets/loaders/horizon.svg";
import modrinth from "./assets/platforms/modrinth.svg";
import curseforge from "./assets/platforms/curseforge.svg";
import ftb from "./assets/platforms/ftb.svg";
import atlauncher from "./assets/platforms/atlauncher.svg";
import technic from "./assets/platforms/technic.svg";
import legacyftb from "./assets/platforms/legacyftb.svg";
import type { Loader } from "./api";

export const loaderIcons: Record<Loader, string> = { vanilla, fabric, forge, neoforge, quilt, liteloader, horizon };

export const platformIcons: Record<string, string> = { modrinth, curseforge, ftb, atlauncher, technic, legacyftb };

export const platformNames: Record<string, string> = {
  modrinth: "Modrinth",
  curseforge: "CurseForge",
  ftb: "FTB",
  atlauncher: "ATLauncher",
  technic: "Technic",
  legacyftb: "Legacy FTB",
};
