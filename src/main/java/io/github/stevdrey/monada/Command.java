package io.github.stevdrey.monada;

import java.text.Normalizer;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;

record Command(Action action, String value) {
    enum Action {
        ANSWER, DISK, MEMORY, SYSTEM, CALCULATOR, EDITOR, NOTE, FILES,
        SEARCH, GITHUB, DOWN, UP, BACK, READ_TITLE,
        LESSON, CHECK, DEMONSTRATE, PLANE_START, PLANE_NEXT, PLANE_REPEAT,
        CLASS_WATCH, CLASS_PRACTICE, CLASS_PAUSE, CLASS_RESUME, CLASS_REPEAT, CLASS_VIEW,
        CLASS_BEGINNER, CLASS_INTERMEDIATE, CLASS_EXPERT, CLASS_SOLO;

        boolean classroom() {
            return name().startsWith("CLASS_") && this != CLASS_VIEW;
        }

        boolean airplane() {
            return this == PLANE_START || this == PLANE_NEXT || this == PLANE_REPEAT;
        }
    }

    static final String HELP = """
            Probá “abre la calculadora”, “escribe una nota comprar café”, “espacio en disco” o “busca recetas de pan”.
            Decí “iniciar tutorial” para practicar un pedido o “avión” para modelar en Blender.""";
    private static final Pattern WITH_TEXT = Pattern.compile(
            "^(?:por favor )?(busca(?:r)?(?: en (?:google|internet))?|busca en la web|"
            + "escribe(?: una nota)?|anota|nota)\\s+(.+)$");

    Command {
        value = value.strip();
        if (value.length() > 500 || value.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n')
                || value.matches("(?s).*[\\p{Cf}].*")) {
            throw new IllegalArgumentException("Texto no válido.");
        }
        boolean payload = switch (action) {
            case NOTE, SEARCH, ANSWER -> true;
            default -> false;
        };
        if (payload == value.isBlank()) throw new IllegalArgumentException("Argumento no válido.");
    }

    static Command answer(String message) { return new Command(Action.ANSWER, message); }

    static Command parse(String input) {
        String original = Normalizer.normalize(input.strip(), Normalizer.Form.NFC);
        if (original.length() > 500 || original.matches("(?s).*[\\p{Cc}\\p{Cf}].*"))
            return answer("Usá una sola línea de hasta 500 caracteres.");
        String normalized = original.toLowerCase(Locale.ROOT)
                .replace('á','a').replace('é','e').replace('í','i').replace('ó','o').replace('ú','u');
        var match = WITH_TEXT.matcher(normalized);
        if (match.matches()) {
            String argument = original.substring(match.start(2)).strip();
            if (argument.isEmpty()) return answer(HELP);
            Action kind = match.group(1).startsWith("busca") ? Action.SEARCH
                    : Action.NOTE;
            return new Command(kind, argument);
        }
        String verb = normalized.replaceAll("[¿?¡!.,]", "").replaceAll(" +"," ")
                .replaceFirst("^por favor ", "").replaceFirst(" por favor$", "")
                .replaceFirst("^(?:abre|abri|abrir|inicia|iniciar|muestra|mostra|ejecuta) (?:el |la )?", "");
        return switch (verb) {
            case "hola", "hola monada", "buenas" -> answer("¡Hola! ¿Practicamos un pedido o te ayudo con tu equipo?");
            case "gracias" -> answer("¡Con gusto! Estoy aquí cuando me necesités.");
            case "que hora es", "hora", "dime la hora" ->
                    answer("Son las " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")) + ".");
            case "calculadora", "la calculadora" -> new Command(Action.CALCULATOR, "");
            case "archivos", "carpeta personal", "mis archivos" -> new Command(Action.FILES, "");
            case "editor", "editor de texto", "bloc de notas" -> new Command(Action.EDITOR, "");
            case "disco", "espacio en disco", "cuanto espacio tengo", "df" -> new Command(Action.DISK, "");
            case "memoria", "memoria disponible", "free" -> new Command(Action.MEMORY, "");
            case "sistema", "version del sistema", "uname" -> new Command(Action.SYSTEM, "");
            case "github", "git hub", "repositorio", "navegador" -> new Command(Action.GITHUB, "");
            case "baja", "bajar", "baja la pagina" -> new Command(Action.DOWN, "");
            case "sube", "subir", "sube la pagina" -> new Command(Action.UP, "");
            case "atras", "volver", "pagina anterior" -> new Command(Action.BACK, "");
            case "lee el titulo", "titulo", "donde estoy" -> new Command(Action.READ_TITLE, "");
            case "tutorial", "practica", "pedido", "practicar pedido", "tutorial de pedidos" -> new Command(Action.LESSON, "");
            case "avion", "tutorial de avion", "tutorial de blender", "modelar un avion", "avion en blender" -> new Command(Action.PLANE_START, "");
            case "siguiente pieza", "siguiente paso del avion", "avanzar avion" -> new Command(Action.PLANE_NEXT, "");
            case "repetir pieza", "repetir paso del avion" -> new Command(Action.PLANE_REPEAT, "");
            case "revisa", "revisar", "revisa el pedido", "siguiente", "que falta" -> new Command(Action.CHECK, "");
            case "completa", "completa el pedido", "hazlo", "hazlo por mi", "demuestra" -> new Command(Action.DEMONSTRATE, "");
            default -> answer(HELP);
        };
    }

    String preview() {
        return switch (action) {
            case ANSWER -> value;
            case DISK -> "Consultar espacio libre con df -Pk /";
            case SYSTEM -> "Consultar el sistema con uname -sr";
            case MEMORY -> "Consultar memoria con free -m";
            case FILES -> "Abrir tu carpeta personal en Archivos";
            case CALCULATOR -> "Abrir la calculadora de GNOME";
            case EDITOR -> "Abrir una ventana del editor de texto";
            case NOTE -> "Escribir en un documento nuevo del editor de GNOME\n“" + value + "”";
            case SEARCH -> "Buscar en Google desde una ventana independiente\n“" + value + "”";
            case GITHUB -> "Abrir github.com/stevdrey/monada-assistant en Chrome";
            case DOWN -> "Bajar en la página de Monada";
            case UP -> "Subir en la página de Monada";
            case BACK -> "Volver a la página anterior de Monada";
            case READ_TITLE -> "Leer el título de la página de Monada. Puede incluir tu búsqueda.";
            case LESSON -> "Abrir la práctica de pedidos con datos ficticios";
            case PLANE_START -> "Abrir o retomar un avión sin texturas en una ventana de práctica de Blender.";
            case PLANE_NEXT -> "Añadir la siguiente pieza del avión en la ventana de práctica de Blender.";
            case PLANE_REPEAT -> "Volver a señalar la pieza actual del avión en Blender, sin añadir objetos.";
            case CLASS_WATCH -> "Ver la demostración del avión y luego practicar en Blender.";
            case CLASS_PRACTICE -> "Abrir la práctica guiada del avión.";
            case CLASS_PAUSE -> "Pausar la clase de Blender.";
            case CLASS_RESUME -> "Continuar la clase de Blender.";
            case CLASS_VIEW -> "Revisar una imagen de la ventana de Blender de la clase.";
            case CLASS_BEGINNER -> "Activar las indicaciones paso a paso.";
            case CLASS_INTERMEDIATE -> "Mostrar los atajos y la ruta del menú.";
            case CLASS_EXPERT -> "Quitar las indicaciones automáticas.";
            case CLASS_SOLO -> "Practicar sin pistas en una escena nueva.";
            case CLASS_REPEAT -> "Repetir la explicación actual.";
            case CHECK -> "Revisar los campos de la práctica local";
            case DEMONSTRATE -> "Rellenar los campos de la práctica con Ana, 4 almuerzos y las 12:30. Se reemplazarán tus respuestas.";
        };
    }
}
