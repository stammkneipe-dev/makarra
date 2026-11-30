// Lets node --experimental-strip-types load src/, whose relative imports omit the .ts extension
// because the Worker tsconfig (protected) does not allow it.
import { registerHooks } from "node:module";

registerHooks({
  resolve(specifier, context, nextResolve) {
    try {
      return nextResolve(specifier, context);
    } catch (error) {
      if (!specifier.startsWith(".") || specifier.endsWith(".ts")) throw error;

      return nextResolve(specifier + ".ts", context);
    }
  },
});
