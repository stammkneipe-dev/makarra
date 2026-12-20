import type { Locale } from "../domain/locale";
import type { Action } from "./ai-schema";

const copy = {
  de: {
    workout:
      "Geh die erste Runde ruhig an, damit du ein Gefühl für die Belastung bekommst. Soll ich eine Übung austauschen?",
    rhythm:
      "Mit festen Tagen musst du nicht jede Woche neu überlegen, wann du trainierst. Passen die Tage zu deinem Alltag?",
    weight:
      "Beim Gewicht sagt dir der Verlauf mehr als ein einzelner Wert. Stimmen Gewicht und Datum so?",
    log: "So können wir beim nächsten Mal vergleichen, wie sich die Einheit angefühlt hat. Möchtest du noch etwas ergänzen?",
    other: "Ich würde es so vorschlagen.",
    invite: "Passt das für dich oder soll ich etwas ändern?",
  },
  en: {
    workout:
      "Take the first round easy to get a feel for the effort. Would you like to swap any of the exercises?",
    rhythm:
      "Having set days takes the guesswork out of fitting training into your week. Would different days work better?",
    weight: "The trend tells you more than a single weigh-in. Do the weight and date look right?",
    log: "This would give us a reference for how the session felt next time we compare. Anything you’d like to add?",
    other: "Here’s what I’d suggest.",
    invite: "Does that work for you, or should we change something?",
  },
  es: {
    workout:
      "Empieza con calma para ver cómo te sientes en la primera ronda. ¿Quieres cambiar algún ejercicio?",
    rhythm:
      "Con días fijos te será más fácil hacer hueco para entrenar cada semana. ¿Te vienen mejor otros días?",
    weight: "La tendencia te dice más que un solo pesaje. ¿Son correctos el peso y la fecha?",
    log: "Así podremos comparar cómo te sentiste en esta sesión con la próxima. ¿Quieres añadir algo?",
    other: "Esta es mi propuesta.",
    invite: "¿Te va bien así o cambiamos algo?",
  },
  pt: {
    workout:
      "Comece com calma para sentir o esforço na primeira rodada. Quer trocar algum exercício?",
    rhythm:
      "Dias fixos ajudam a encaixar os treinos na sua semana. Outros dias funcionariam melhor?",
    weight: "A tendência diz mais do que uma única pesagem. O peso e a data estão certos?",
    log: "Assim podemos comparar como você se sentiu neste treino e no próximo. Quer acrescentar algo?",
    other: "Minha sugestão é esta.",
    invite: "Está bom assim ou quer mudar algo?",
  },
  uk: {
    workout:
      "Почни спокійно, щоб відчути навантаження в першому колі. Хочеш замінити якусь вправу?",
    rhythm:
      "З фіксованими днями легше знайти час для тренувань щотижня. Може, тобі зручніше в інші дні?",
    weight: "Зміна ваги з часом говорить більше, ніж одне зважування. Вага й дата правильні?",
    log: "Так ми зможемо порівняти твої відчуття на цьому й наступному тренуваннях. Хочеш щось додати?",
    other: "Ось моя пропозиція.",
    invite: "Тобі так підходить чи щось змінимо?",
  },
  ar: {
    workout: "ابدأ بهدوء لتقدّر المجهود في الجولة الأولى. هل تود تبديل أي تمرين؟",
    rhythm: "تحديد أيام ثابتة يساعدك على تخصيص وقت للتمرين كل أسبوع. هل تناسبك أيام أخرى أكثر؟",
    weight: "تغيّر وزنك مع الوقت أهم من قراءة واحدة. هل الوزن والتاريخ صحيحان؟",
    log: "بهذا يمكننا مقارنة شعورك في هذه الحصة بالحصة المقبلة. هل تود إضافة شيء؟",
    other: "هذا ما أقترحه عليك.",
    invite: "هل يناسبك ذلك أم نغيّر شيئًا؟",
  },
} satisfies Record<
  Locale,
  Readonly<Record<"workout" | "rhythm" | "weight" | "log" | "other" | "invite", string>>
>;

export function fallback(locale: Locale, action: Action, spoken: string): string {
  const local = copy[locale];

  if (spoken.length > 0) return `${spoken} ${local.invite}`;

  if ((action.kind === "start" || action.kind === "days") && action.weekdays.length > 0)
    return local.rhythm;

  if (action.kind === "schedule" || action.kind === "edit" || action.kind === "ready")
    return local.workout;

  if (action.kind === "tool") {
    if (action.name === "log_bodyweight") return local.weight;

    if (action.name === "create_plan" || action.name === "create_template") return local.workout;

    if (action.name === "log_swim" || action.name === "log_strength_session") return local.log;
  }

  return `${local.other} ${local.invite}`;
}
