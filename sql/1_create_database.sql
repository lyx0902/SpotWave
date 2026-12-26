-- SpotWave Sharded Database Initialization
-- Creates two UTF-8 (utf8mb4) physical databases: wave_0 and wave_1

CREATE DATABASE IF NOT EXISTS `wave_0`
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_unicode_ci;

CREATE DATABASE IF NOT EXISTS `wave_1`
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_unicode_ci;
