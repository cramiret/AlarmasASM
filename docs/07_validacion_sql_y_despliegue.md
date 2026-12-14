# Validacion nativa y despliegue v0.1

El usuario ejecuto scriptTestingExportador.sql el lunes 14/12/2026 en UserManagement, SQL Server 2008 R2 10.50.1600.1. Captura compartida: cinco controles OK (carga inicial, repeticion inicial, cierre con continuidad, repeticion continuidad, archivo antiguo); 7 recibos, 1 activa y 1 cerrada esperados; cierre por trigger sin duplicados; ROLLBACK sin filas de prueba y transacciones abiertas=0. No se ha verificado conexion JDBC desde Java.

Se autoriza priorizar subida y compilacion del despliegue por archivos. El JAR nuevo usa exclusivamente net.nextret.alarmas.asm y Gson; los prototipos asm se conservan en el repositorio como referencia. Ver README_PREPRODUCTIVO.md para ejecucion y limites.
