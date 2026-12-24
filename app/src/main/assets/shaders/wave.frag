#version 300 es
precision mediump float;
in float keep; out vec4 o;
void main(){ if(keep<.5)discard; o=vec4(.92,.95,.92,1)*.11; }
