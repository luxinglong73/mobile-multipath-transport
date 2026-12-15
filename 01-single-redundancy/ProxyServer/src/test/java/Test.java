public class Test {

    public Man man;

    public class Man{
        int age;
        String name;

        Man(int a ,String n){
            this.age=a;
            this.name=n;

    }

    public int getAge() {
        return age;
    }

    public void setAge(int age) {
        this.age = age;
    }
        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }
    }

    public void test(){
        man=new Man(5,"zhangsan");
        System.out.println(man);
    }

}
