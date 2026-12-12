package com.hydra.assistant;
interface IHydraTouch {
    String[] pressCalculatorKeys(in String[] keys) = 1;
    String[] tapYouTubeControl(String label) = 2;
    String inspect() = 3;
    void cancel() = 4;
    String[] screenAction(String action, String target, String text) = 5;
    void destroy() = 16777114;
}
