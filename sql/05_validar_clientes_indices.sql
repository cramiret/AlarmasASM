/* AlarmasASM v0.1 - diagnostico SQL revision 2, SOLO LECTURA, SQL Server 2008 R2.

   Ejecutar completo en SSMS. Devuelve cinco conjuntos de resultados.
   Solo consulta dbo.Clientes y valores de ejemplo definidos en CTE.
   No crea objetos, no cambia filas, no ejecuta el motor de alarmas,
   no toca la cola y no envia notificaciones. No abre ni cierra transacciones.
   Requiere permiso SELECT sobre dbo.Clientes de UserManagement.

   Esperado con el catalogo de la captura:
   1. Contexto: base UserManagement.
   2. Catalogo: idCliente=1 / itnow-asm e idCliente=2 / bsm-asm con OK.
      Otros clientes sin indice pueden aparecer SIN_INDICE_CONFIGURADO.
   3. Asociaciones esperadas: dos filas OK.
   4. Casos de resolucion: ocho filas OK_* (incluidos los rechazos esperados).
   5. Validacion de nombres: diez filas OK, con nombres validos e invalidos.

   Corrige el falso ERROR_NOMBRE_INDICE observado en itnow-asm y bsm-asm.
   Retira guion, punto y guion bajo antes de comprobar letras/digitos, para
   evitar su interpretacion dentro de conjuntos LIKE. No transforma el indice
   almacenado ni modifica la comprobacion exacta de asociaciones.

   La comparacion binaria y la longitud conservan mayusculas y espacios:
   no se aprueba por accidente ITNOW-ASM ni 'itnow-asm ' por la collation SQL.
   Es una validacion SQL del catalogo y ejemplos, no una prueba del driver JDBC
   ni de permisos de Elasticsearch. No incluye credenciales.
*/
USE [UserManagement];
SET NOCOUNT ON;

-- 1. Contexto real de ejecucion.
SELECT N'1_CONTEXTO' AS Prueba,
       DB_NAME() AS BaseActual,
       CONVERT(nvarchar(128),SERVERPROPERTY('ServerName')) AS Servidor,
       CONVERT(nvarchar(128),SERVERPROPERTY('ProductVersion')) AS VersionMotor,
       SUSER_SNAME() AS LoginSql,
       USER_NAME() AS UsuarioBase;

-- 2. Catalogo completo y validacion de nombres/asignacion unica.
;WITH Catalogo AS (
    SELECT idCliente,NombreCliente,
           CONVERT(nvarchar(4000),IndexElasticCliente) COLLATE Latin1_General_BIN2 AS Indice
    FROM dbo.Clientes
), Revisado AS (
    SELECT idCliente,NombreCliente,Indice,
           COUNT(*) OVER (PARTITION BY Indice,DATALENGTH(Indice)) AS RepeticionesIndice
    FROM Catalogo
)
SELECT N'2_CATALOGO' AS Prueba,idCliente,NombreCliente,Indice AS IndexElasticCliente,
       DATALENGTH(Indice)/2 AS LongitudConEspacios,
       CASE WHEN Indice IS NULL OR LEN(Indice)=0 THEN NULL
            ELSE RepeticionesIndice END AS AsignacionesDelMismoIndice,
       CASE
           WHEN Indice IS NULL OR LEN(Indice)=0 THEN N'SIN_INDICE_CONFIGURADO'
           WHEN idCliente IS NULL OR idCliente<1 THEN N'ERROR_ID_CLIENTE'
           WHEN DATALENGTH(Indice)<>DATALENGTH(LTRIM(RTRIM(Indice))) THEN N'ERROR_ESPACIOS_EXTREMOS'
           WHEN LEN(Indice)>255 THEN N'ERROR_LONGITUD_INDICE'
           WHEN LEFT(Indice,1) NOT LIKE N'[a-z0-9]'
             OR REPLACE(REPLACE(REPLACE(Indice,N'-',N''),N'_',N''),N'.',N'')
                COLLATE Latin1_General_BIN2 LIKE N'%[^a-z0-9]%' THEN N'ERROR_NOMBRE_INDICE'
           WHEN RepeticionesIndice<>1 THEN N'ERROR_INDICE_DUPLICADO'
           ELSE N'OK'
       END AS Resultado
FROM Revisado
ORDER BY idCliente;

-- 3. Asociaciones confirmadas por el usuario y su captura.
-- No se utiliza NombreCliente para deducir el indice.
;WITH Esperados AS (
    SELECT 1 AS idClienteEsperado,CONVERT(nvarchar(255),N'itnow-asm') AS Indice
    UNION ALL SELECT 2,N'bsm-asm'
)
SELECT N'3_ASOCIACIONES_ESPERADAS' AS Prueba,
       e.Indice AS IndiceLogico,e.idClienteEsperado,
       COUNT(c.idCliente) AS ClientesEncontrados,
       MIN(c.idCliente) AS idClienteEncontrado,
       CASE WHEN COUNT(c.idCliente)=1 AND MIN(c.idCliente)=e.idClienteEsperado
            THEN N'OK' ELSE N'ERROR_ASOCIACION_O_DUPLICADO' END AS Resultado
FROM Esperados AS e
LEFT JOIN dbo.Clientes AS c
  ON CONVERT(varbinary(8000),CONVERT(nvarchar(4000),c.IndexElasticCliente))
     = CONVERT(varbinary(8000),e.Indice)
GROUP BY e.Indice,e.idClienteEsperado
ORDER BY e.idClienteEsperado;

-- 4. Ejemplos del nombre logico, indice fisico y rollover.
-- Los nombres de prueba no se crean en ninguna tabla ni en Elasticsearch.
-- El formato observado es .ds-<indice-logico>-yyyy.MM.dd-<generacion de 6+ digitos>.
-- Como el lector, solo reconoce esa estructura; no infiere aliases ni prefijos.
;WITH Casos AS (
    SELECT 1 AS Caso,CONVERT(nvarchar(512),N'itnow-asm') AS IndiceDocumento,1 AS idClienteEsperado
    UNION ALL SELECT 2,N'bsm-asm',2
    UNION ALL SELECT 3,N'.ds-itnow-asm-2026.09.21-000001',1
    UNION ALL SELECT 4,N'.ds-itnow-asm-2026.12.09-000123',1
    UNION ALL SELECT 5,N'.ds-bsm-asm-2026.12.09-000001',2
    UNION ALL SELECT 6,N'.ds-itnow-asm-extra-2026.12.09-000001',NULL
    UNION ALL SELECT 7,N'.ds-itnow-asm-2026.12.09-abc123',NULL
    UNION ALL SELECT 8,N'.ds-itnow-asm-2026.12.09-000001-extra',NULL
), Separador AS (
    SELECT Caso,IndiceDocumento COLLATE Latin1_General_BIN2 AS IndiceDocumento,
           idClienteEsperado,CHARINDEX(N'-',REVERSE(IndiceDocumento)) AS PosGuionDesdeFinal
    FROM Casos
), Partes AS (
    SELECT Caso,IndiceDocumento,idClienteEsperado,
           RIGHT(IndiceDocumento,CASE WHEN PosGuionDesdeFinal>0 THEN PosGuionDesdeFinal-1 ELSE 0 END) AS Generacion,
           SUBSTRING(IndiceDocumento,
                     CASE WHEN LEN(IndiceDocumento)-PosGuionDesdeFinal-9>0
                          THEN LEN(IndiceDocumento)-PosGuionDesdeFinal-9 ELSE 1 END,10) AS FechaIndice,
           SUBSTRING(IndiceDocumento,
                     CASE WHEN LEN(IndiceDocumento)-PosGuionDesdeFinal-10>0
                          THEN LEN(IndiceDocumento)-PosGuionDesdeFinal-10 ELSE 1 END,1) AS GuionAntesFecha,
           SUBSTRING(IndiceDocumento,5,
                     CASE WHEN LEN(IndiceDocumento)-PosGuionDesdeFinal-15>0
                          THEN LEN(IndiceDocumento)-PosGuionDesdeFinal-15 ELSE 0 END) AS CandidatoLogico
    FROM Separador
), Normalizados AS (
    SELECT Caso,IndiceDocumento,idClienteEsperado,
           CASE WHEN LEFT(IndiceDocumento,4)=N'.ds-'
                  AND LEN(CandidatoLogico)>0 AND LEN(Generacion)>=6
                  AND Generacion NOT LIKE N'%[^0-9]%'
                  AND FechaIndice LIKE N'[0-9][0-9][0-9][0-9].[0-9][0-9].[0-9][0-9]'
                  AND GuionAntesFecha=N'-'
                THEN CandidatoLogico ELSE IndiceDocumento END AS IndiceLogico
    FROM Partes
)
SELECT N'4_RESOLUCION_INDICES' AS Prueba,
       n.Caso,n.IndiceDocumento,n.IndiceLogico,n.idClienteEsperado,
       COUNT(c.idCliente) AS ClientesEncontrados,
       MIN(c.idCliente) AS idClienteEncontrado,
       CASE WHEN n.idClienteEsperado IS NULL AND COUNT(c.idCliente)=0
                 THEN N'OK_RECHAZADO_SIN_ASOCIACION'
            WHEN n.idClienteEsperado IS NOT NULL AND COUNT(c.idCliente)=1
                 AND MIN(c.idCliente)=n.idClienteEsperado THEN N'OK_RESUELTO'
            ELSE N'ERROR_RESOLUCION_O_CATALOGO' END AS Resultado
FROM Normalizados AS n
LEFT JOIN dbo.Clientes AS c
  ON CONVERT(varbinary(8000),CONVERT(nvarchar(4000),c.IndexElasticCliente))
     = CONVERT(varbinary(8000),n.IndiceLogico)
GROUP BY n.Caso,n.IndiceDocumento,n.IndiceLogico,n.idClienteEsperado
ORDER BY n.Caso;

-- 5. Regresion del validador de nombres, independiente de los datos del catalogo.
-- Los ejemplos solo existen en esta consulta. Valido=1 / invalido=0.
;WITH Ejemplos AS (
    SELECT 1 AS Caso,CONVERT(nvarchar(255),N'itnow-asm') AS Indice,1 AS ValidoEsperado
    UNION ALL SELECT 2,N'bsm-asm',1
    UNION ALL SELECT 3,N'a0_b.c-1',1
    UNION ALL SELECT 4,N'9cliente-asm',1
    UNION ALL SELECT 5,N'ITNOW-ASM',0
    UNION ALL SELECT 6,N'itnow-asm ',0
    UNION ALL SELECT 7,N'itnow-*',0
    UNION ALL SELECT 8,N'https://node:9200/itnow-asm',0
    UNION ALL SELECT 9,N'.itnow-asm',0
    UNION ALL SELECT 10,N'',0
), Validados AS (
    SELECT Caso,Indice,ValidoEsperado,
           CASE WHEN Indice IS NULL OR LEN(Indice)=0 THEN 0
                WHEN DATALENGTH(Indice)<>DATALENGTH(LTRIM(RTRIM(Indice))) THEN 0
                WHEN LEN(Indice)>255 THEN 0
                WHEN LEFT(Indice,1) COLLATE Latin1_General_BIN2 NOT LIKE N'[a-z0-9]'
                  OR REPLACE(REPLACE(REPLACE(Indice,N'-',N''),N'_',N''),N'.',N'')
                     COLLATE Latin1_General_BIN2 LIKE N'%[^a-z0-9]%' THEN 0
                ELSE 1 END AS ValidoEncontrado
    FROM Ejemplos
)
SELECT N'5_REGRESION_NOMBRES' AS Prueba,Caso,
       N'['+Indice+N']' AS IndiceEntreCorchetes,
       ValidoEsperado,ValidoEncontrado,
       CASE WHEN ValidoEsperado=ValidoEncontrado THEN N'OK'
            ELSE N'ERROR_VALIDACION' END AS Resultado
FROM Validados
ORDER BY Caso;
