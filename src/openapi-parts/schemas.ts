import { errorSchemas } from "./errors";
import { schemas1 } from "./schemas-1";
import { schemas2 } from "./schemas-2";
import { schemas3 } from "./schemas-3";
import { schemas4 } from "./schemas-4";
import { schemas5 } from "./schemas-5";
import { schemas6 } from "./schemas-6";
import { schemas7 } from "./schemas-7";
import { schemas8 } from "./schemas-8";
import { schemas9 } from "./schemas-9";

export const schemas = {
  ...errorSchemas,
  ...schemas1,
  ...schemas2,
  ...schemas3,
  ...schemas4,
  ...schemas5,
  ...schemas6,
  ...schemas7,
  ...schemas8,
  ...schemas9,
};
