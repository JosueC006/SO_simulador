package sosimulator.io;

import java.util.List;

public record ScheduleResult(String algorithm, List<Integer> path, int totalMovement) {

    public static ScheduleResult fromPath(String algorithm, List<Integer> path) {
        int total = 0;
        for (int i = 1; i < path.size(); i++)
            total += Math.abs(path.get(i) - path.get(i - 1));
        return new ScheduleResult(algorithm, path, total);
    }

    /** Formato do Exemplo 2.1. */
    public String render() {
        StringBuilder order = new StringBuilder();
        StringBuilder expr = new StringBuilder();
        StringBuilder values = new StringBuilder();
        for (int i = 0; i < path.size(); i++) {
            if (i > 0) order.append(" -> ");
            order.append(path.get(i));
            if (i > 0) {
                int a = path.get(i - 1), b = path.get(i);
                if (i > 1) { expr.append(" + "); values.append(" + "); }
                expr.append("|").append(a).append("-").append(b).append("|");
                values.append(Math.abs(a - b));
            }
        }
        return String.format("--- ESCALONAMENTO DE DISCO: %s ---%n"
                        + "Ordem de Atendimento : %s%n"
                        + "Deslocamento da Cabeça: %s%n"
                        + "Total de Movimento    : %s = %d trilhas%n",
                algorithm, order, expr, values, totalMovement);
    }
}
