public value record Vec3(double x, double y, double z) {
  public Vec3 add(Vec3 o) { return new Vec3(x+o.x, y+o.y, z+o.z); }
}
