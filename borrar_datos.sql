-- Borra TODOS los datos de FideBank (clientes, cuentas y transacciones) pero deja las tablas creadas.
-- Ejecutar con el servidor de FideBank (MainServidor) APAGADO, y el servidor de Java DB encendido.
-- En NetBeans: Services > Databases > Java DB > FideBankDB > clic derecho > Connect, luego clic derecho > Execute Command, pegar y ejecutar.
-- El orden importa: primero lo que depende de otras tablas (llaves foráneas).
DELETE FROM TRANSACCION;
DELETE FROM CUENTA;
DELETE FROM CLIENTE;
-- Reinicia el contador de números de transacción para que la próxima sea la 1
ALTER TABLE TRANSACCION ALTER COLUMN ID_TRANSACCION RESTART WITH 1;
