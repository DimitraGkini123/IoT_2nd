cd /d %~dp0
set SRV=leshan-server-demo\target\leshan-server-demo-2.0.0-SNAPSHOT-jar-with-dependencies.jar
set CLI=leshan-client-demo\target\leshan-client-demo-2.0.0-SNAPSHOT-jar-with-dependencies.jar
start "RoomControl" java -jar %SRV%
timeout /t 5
start "Sensor"  java -jar %CLI% -n sensor1 -presence
start "LED"     java -jar %CLI% -n led1 -luminaire -lum LED -pp 40
start "Halogen" java -jar %CLI% -n hal1 -luminaire -lum Halogen -pp 60
start "Demand"  java -jar %CLI% -n dr1 -demand